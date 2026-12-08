package io.github.missingus3r.alphasavings.data

import com.mongodb.client.model.Filters
import com.mongodb.client.model.ReplaceOneModel
import com.mongodb.client.model.ReplaceOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import org.bson.Document
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.bson.types.ObjectId
import io.github.missingus3r.alphasavings.logic.Merge
import kotlin.coroutines.cancellation.CancellationException

sealed interface SyncState {
    data object Idle : SyncState
    data object Running : SyncState
    data class Ok(val at: Long) : SyncState
    data class Failed(val reason: String, val at: Long) : SyncState
}

/**
 * Empareja la copia local con la base `ahorros` de Mongo (colecciones `cuentas`, `movimientos`
 * y `metas`, un documento por cosa con `_id` = id). Baja todo, mezcla quedándose con lo más
 * nuevo y sube lo que el teléfono tenía más nuevo. Son pocos datos: bajar todo es lo simple.
 */
class Sync(private val store: Store, private val gw: MongoGateway) {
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

                val remote = Snapshot(accounts.all(), movements.all(), goals.all(), settings.all())
                val unreadable = accounts.bad + movements.bad + goals.bad + settings.bad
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

    /**
     * Documento de Mongo a JSON a mano: un número entero puede venir como Int32, Int64 o Double
     * (si lo escribió otro programa, p. ej. Node), y kotlinx no lee "1.7E12" como Long.
     */
    private fun toJson(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is Map<*, *> -> JsonObject(v.entries.associate { (k, x) -> k.toString() to toJson(x) })
        is List<*> -> JsonArray(v.map { toJson(it) })
        is String -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        is Int, is Long -> JsonPrimitive((v as Number).toLong())
        is Number -> v.toDouble().let { d ->
            if (d == Math.rint(d) && kotlin.math.abs(d) < 9e15) JsonPrimitive(d.toLong()) else JsonPrimitive(d)
        }
        is java.util.Date -> JsonPrimitive(v.time)
        is ObjectId -> JsonPrimitive(v.toHexString())
        else -> JsonPrimitive(v.toString())
    }

    private inner class Coll<T : Synced>(
        private val c: com.mongodb.kotlin.client.coroutine.MongoCollection<Document>,
        private val ser: KSerializer<T>,
    ) {
        /** ids de documentos que están en Mongo pero no se pudieron leer. */
        val bad = mutableSetOf<String>()

        suspend fun all(): List<T> {
            bad.clear()
            return c.find().toList().mapNotNull { d ->
                val id = d["_id"]?.toString()
                d.remove("_id")
                runCatching { json.decodeFromJsonElement(ser, toJson(d)) }
                    .onFailure { System.err.println("[Sync] no se pudo leer $id: $it"); id?.let(bad::add) }
                    .getOrNull()
            }
        }

        suspend fun push(items: List<T>) {
            if (items.isEmpty()) return
            c.bulkWrite(items.map { x ->
                val doc = Document("_id", x.id).apply { putAll(Document.parse(json.encodeToString(ser, x))) }
                ReplaceOneModel(Filters.eq("_id", x.id), doc, ReplaceOptions().upsert(true))
            })
        }
    }
}
