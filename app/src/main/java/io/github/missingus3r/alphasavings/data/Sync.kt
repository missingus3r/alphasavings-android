package io.github.missingus3r.alphasavings.data

import com.mongodb.client.model.Filters
import com.mongodb.client.model.ReplaceOneModel
import com.mongodb.client.model.ReplaceOptions
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.bson.Document
import io.github.missingus3r.alphasavings.logic.Merge
import kotlin.coroutines.cancellation.CancellationException

sealed interface SyncState {
    data object Idle : SyncState
    data object Running : SyncState
    data class Ok(val at: Long) : SyncState
    data class Failed(val reason: String, val at: Long) : SyncState
}

/**
 * Empareja la copia local con la base `ahorros` de Mongo (colecciones `cuentas`, `movimientos`,
 * `metas`, `ajustes` y las de gastos: `gastos`, `gastos_pagos` y `gastos_listas`; un documento por cosa
 * con `_id` = id). Baja todo, mezcla quedándose con lo más
 * nuevo y sube lo que el teléfono tenía más nuevo. Son pocos datos: bajar todo es lo simple.
 *
 * Documentos y métricas (`documentos`, `metricas`) van aparte: se copian en un solo sentido, solo si cambiaron,
 * y nunca se suben.
 */
class Sync(private val store: Store, private val gw: MongoGateway, private val docs: DocsStore) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Mutex()

    private val _state = MutableStateFlow<SyncState>(SyncState.Idle)
    val state: StateFlow<SyncState> = _state.asStateFlow()

    suspend fun run() = lock.withLock {
        withContext(Dispatchers.IO) {
            _state.value = SyncState.Running
            try {
                val db = gw.db() ?: throw IllegalStateException(
                    (gw.state.value as? MongoState.Failed)?.reason ?: "sin conexión a Mongo",
                )
                val accounts = Coll(db.getCollection<Document>("cuentas"), Account.serializer())
                val movements = Coll(db.getCollection<Document>("movimientos"), Movement.serializer())
                val goals = Coll(db.getCollection<Document>("metas"), Goal.serializer())
                val settings = Coll(db.getCollection<Document>("ajustes"), Settings.serializer())
                // Gastos (como el escritorio): conservan los campos que no conocen y escriben los enteros como Int64.
                val expenses = Coll(db.getCollection<Document>("gastos"), Bson.keepExtra(Expense.serializer()), longs = true)
                val payments = Coll(db.getCollection<Document>("gastos_pagos"), Bson.keepExtra(Payment.serializer()), longs = true)
                val lists = Coll(db.getCollection<Document>("gastos_listas"), Bson.keepExtra(ExpenseLists.serializer()), longs = true)

                val remote = Snapshot(accounts.all(), movements.all(), goals.all(), settings.all(),
                    expenses.all(), payments.all(), lists.all())
                val unreadable = accounts.bad + movements.bad + goals.bad + settings.bad + expenses.bad + payments.bad + lists.bad
                // La mezcla se hace contra lo local de este momento: lo que se tocó mientras se
                // bajaba no se pierde.
                val merged = synchronized(store) {
                    Merge.snapshots(store.snap.value, remote).also { store.replace(it) }
                }
                // Lo que está en Mongo pero no se pudo leer no se pisa nunca.
                accounts.push(Merge.toPush(merged.accounts, remote.accounts).filter { it.id !in unreadable })
                movements.push(Merge.toPush(merged.movements, remote.movements).filter { it.id !in unreadable })
                goals.push(Merge.toPush(merged.goals, remote.goals).filter { it.id !in unreadable })
                settings.push(Merge.toPush(merged.settings, remote.settings).filter { it.id !in unreadable })
                expenses.push(Merge.toPush(merged.expenses, remote.expenses).filter { it.id !in unreadable })
                payments.push(Merge.toPush(merged.payments, remote.payments).filter { it.id !in unreadable })
                lists.push(Merge.toPush(merged.expenseLists, remote.expenseLists).filter { it.id !in unreadable })
                // Al final: si fallan, lo propio ya quedó arriba.
                mirrorDocs(db)
                _state.value = SyncState.Ok(System.currentTimeMillis())
            } catch (e: CancellationException) {
                _state.value = SyncState.Idle
                throw e
            } catch (e: Throwable) {
                gw.noteFailure(e)
                System.err.println("[Sync] $e")
                val raw = e.message.orEmpty()
                val unauthorized = "Unauthorized" in raw || "requires authentication" in raw
                _state.value = SyncState.Failed(
                    if (unauthorized) "falta el usuario y la contraseña en la URI (Ajustes)"
                    else (gw.state.value as? MongoState.Failed)?.reason ?: e.message ?: e.javaClass.simpleName,
                    System.currentTimeMillis(),
                )
            }
        }
    }

    /** Baja documentos y métricas si cambió su huella (la sync corre cada 2 minutos: casi siempre no hay nada). */
    private suspend fun mirrorDocs(db: MongoDatabase) {
        val old = docs.copy.value
        val d = pull(db, "documentos", old.documentsPrint, DocsStore::readDoc)
        val m = pull(db, "metricas", old.metricsPrint, DocsStore::readMetric)
        if (d == null && m == null) return
        docs.replace(old.copy(
            documents = d?.second ?: old.documents, documentsPrint = d?.first ?: old.documentsPrint,
            metrics = m?.second ?: old.metrics, metricsPrint = m?.first ?: old.metricsPrint,
        ))
    }

    /** null = igual que la última vez. La huella se toma antes de bajar: si cambia en el medio, la próxima lo ve. */
    private suspend fun <T : Any> pull(db: MongoDatabase, name: String, seen: Fingerprint, read: (Document) -> T?): Pair<Fingerprint, List<T>>? {
        val c = db.getCollection<Document>(name)
        val now = Fingerprint.of(c.aggregate<Document>(Fingerprint.pipeline).firstOrNull())
        return if (now == seen) null else now to c.find().toList().mapNotNull(read)
    }

    private inner class Coll<T : Synced>(
        private val c: com.mongodb.kotlin.client.coroutine.MongoCollection<Document>,
        private val ser: KSerializer<T>,
        /** Enteros como Int64 y montos como Double (si no, `Document.parse` deja los enteros chicos en Int32). */
        private val longs: Boolean = false,
    ) {
        /** ids de documentos que están en Mongo pero no se pudieron leer. */
        val bad = mutableSetOf<String>()

        suspend fun all(): List<T> {
            bad.clear()
            return c.find().toList().mapNotNull { d ->
                val id = d["_id"]?.toString()
                d.remove("_id")
                // Como el escritorio: un documento sin `id` usa su `_id`.
                if (longs && !d.containsKey("id") && id != null) d["id"] = id
                runCatching { json.decodeFromJsonElement(ser, Bson.toJson(d)) }
                    .onFailure { System.err.println("[Sync] no se pudo leer $id: $it"); id?.let(bad::add) }
                    .getOrNull()
            }
        }

        suspend fun push(items: List<T>) {
            if (items.isEmpty()) return
            c.bulkWrite(items.map { x ->
                val body = if (longs) Bson.toDocument(json.encodeToJsonElement(ser, x).jsonObject) else Document.parse(json.encodeToString(ser, x))
                val doc = Document("_id", x.id).apply { putAll(body) }
                ReplaceOneModel(Filters.eq("_id", x.id), doc, ReplaceOptions().upsert(true))
            })
        }
    }
}
