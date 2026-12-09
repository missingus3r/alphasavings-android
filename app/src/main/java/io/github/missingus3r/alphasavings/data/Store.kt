package io.github.missingus3r.alphasavings.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Copia local de todo (un JSON en el teléfono). La app lee y escribe siempre acá, con o sin
 * internet; [Sync] la empareja con Mongo después.
 */
class Store(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _snap = MutableStateFlow(load())
    val snap: StateFlow<Snapshot> = _snap.asStateFlow()

    /** Avisa que hubo un cambio local (la app lo usa para sincronizar enseguida). */
    var onLocalChange: () -> Unit = {}

    private fun load(): Snapshot =
        runCatching { json.decodeFromString<Snapshot>(file.readText()) }.getOrDefault(Snapshot())

    @Synchronized
    fun replace(s: Snapshot) {
        _snap.value = s
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(s))
        tmp.renameTo(file).takeIf { it } ?: run { file.writeText(tmp.readText()); tmp.delete() }
    }

    private fun edit(f: (Snapshot) -> Snapshot) {
        synchronized(this) { replace(f(_snap.value)) }
        onLocalChange()
    }

    private fun now() = System.currentTimeMillis()
    private fun newId() = UUID.randomUUID().toString()

    private inline fun <T : Synced> List<T>.upsert(item: T): List<T> =
        if (any { it.id == item.id }) map { if (it.id == item.id) item else it } else this + item

    fun saveAccount(
        id: String?, bank: String, number: String, currency: Currency,
        kind: Account.Kind = Account.Kind.SAVINGS, rate: Double = 0.0, startDate: String? = null, endDate: String? = null,
        compound: Boolean? = null,
    ) = edit { s ->
        val old = s.accounts.find { it.id == id }
        // `compound` solo cuenta en inversiones; en los otros tipos se deja lo que hubiera.
        val comp = if (kind == Account.Kind.INVEST) compound else old?.compound
        val a = old?.copy(bank = bank, number = number, currency = currency, kind = kind, rate = rate,
            startDate = startDate, endDate = endDate, compound = comp, updatedAt = now())
            ?: Account(newId(), bank, number, currency, now(), now(), kind = kind, rate = rate, startDate = startDate, endDate = endDate, compound = comp)
        s.copy(accounts = s.accounts.upsert(a))
    }

    /** Borra la cuenta y sus movimientos. */
    fun deleteAccount(id: String) = edit { s ->
        val t = now()
        s.copy(
            accounts = s.accounts.map { if (it.id == id) it.copy(deleted = true, updatedAt = t) else it },
            movements = s.movements.map { if (it.accountId == id && !it.deleted) it.copy(deleted = true, updatedAt = t) else it },
        )
    }

    fun addMovement(accountId: String, amount: Double, kind: Movement.Kind, note: String = "", fromEmergency: Boolean = false) = edit { s ->
        val t = now()
        s.copy(movements = s.movements + Movement(newId(), accountId, amount, kind, t, note.trim(), t,
            fromEmergency = fromEmergency && kind == Movement.Kind.OUT))
    }

    /** Corrige un movimiento ya cargado (monto o nota) sin agregar otro. */
    fun editMovement(id: String, amount: Double, note: String) = edit { s ->
        s.copy(movements = s.movements.map { if (it.id == id) it.copy(amount = amount, note = note.trim(), updatedAt = now()) else it })
    }

    /** Guarda el orden de las cuentas tal como quedó después de arrastrar. */
    fun reorderAccounts(ids: List<String>) = edit { s ->
        val t = now()
        s.copy(accounts = s.accounts.map { a ->
            val i = ids.indexOf(a.id)
            if (i >= 0 && a.order != i) a.copy(order = i, updatedAt = t) else a
        })
    }

    /** Orden de las metas = prioridad (1 la primera). */
    fun reorderGoals(ids: List<String>) = edit { s ->
        val t = now()
        s.copy(goals = s.goals.map { g ->
            val i = ids.indexOf(g.id)
            if (i >= 0 && g.order != i + 1) g.copy(order = i + 1, updatedAt = t) else g
        })
    }

    fun deleteMovement(id: String) = edit { s ->
        s.copy(movements = s.movements.map { if (it.id == id) it.copy(deleted = true, updatedAt = now()) else it })
    }

    fun saveGoal(
        id: String?, name: String, target: Double, currency: Currency, deadline: String, accountId: String?,
        priority: Int? = null, percent: Double? = null,
    ) = edit { s ->
        val old = s.goals.find { it.id == id }
        val live = s.goals.filter { !it.deleted && it.id != id }
        val g = old?.copy(name = name, target = target, currency = currency, deadline = deadline, accountId = accountId,
            percent = percent, updatedAt = now())
            ?: Goal(newId(), name, target, currency, deadline, accountId, now(), now(), percent = percent)
        // La prioridad elegida se inserta en ese lugar y corre a las demás.
        val ordered = live.sortedWith(compareBy({ it.order ?: Int.MAX_VALUE }, { it.deadline })).toMutableList()
        val pos = ((priority ?: old?.order ?: (ordered.size + 1)) - 1).coerceIn(0, ordered.size)
        ordered.add(pos, g)
        val t = now()
        val renum = ordered.mapIndexed { i, x -> if (x.order != i + 1) x.copy(order = i + 1, updatedAt = t) else x }
        s.copy(goals = renum.fold(s.goals) { acc, x -> acc.upsert(x) })
    }

    /** Fondo de emergencia (% del total) y su piso (% del objetivo). Se sincroniza con Mongo. */
    fun saveSettings(emergencyPct: Double, floorPct: Double) = edit { s ->
        val c = s.config.copy(emergencyPct = emergencyPct, floorPct = floorPct, updatedAt = now())
        s.copy(settings = s.settings.filter { it.id != c.id } + c)
    }

    fun deleteGoal(id: String) = edit { s ->
        s.copy(goals = s.goals.map { if (it.id == id) it.copy(deleted = true, updatedAt = now()) else it })
    }
}
