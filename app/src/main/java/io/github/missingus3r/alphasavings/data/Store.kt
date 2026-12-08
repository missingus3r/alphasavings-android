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
    ) = edit { s ->
        val old = s.accounts.find { it.id == id }
        val a = old?.copy(bank = bank, number = number, currency = currency, kind = kind, rate = rate,
            startDate = startDate, endDate = endDate, updatedAt = now())
            ?: Account(newId(), bank, number, currency, now(), now(), kind = kind, rate = rate, startDate = startDate, endDate = endDate)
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

    fun addMovement(accountId: String, amount: Double, kind: Movement.Kind, note: String = "") = edit { s ->
        val t = now()
        s.copy(movements = s.movements + Movement(newId(), accountId, amount, kind, t, note.trim(), t))
    }

    fun deleteMovement(id: String) = edit { s ->
        s.copy(movements = s.movements.map { if (it.id == id) it.copy(deleted = true, updatedAt = now()) else it })
    }

    fun saveGoal(id: String?, name: String, target: Double, currency: Currency, deadline: String, accountId: String?) = edit { s ->
        val old = s.goals.find { it.id == id }
        val g = old?.copy(name = name, target = target, currency = currency, deadline = deadline, accountId = accountId, updatedAt = now())
            ?: Goal(newId(), name, target, currency, deadline, accountId, now(), now())
        s.copy(goals = s.goals.upsert(g))
    }

    fun deleteGoal(id: String) = edit { s ->
        s.copy(goals = s.goals.map { if (it.id == id) it.copy(deleted = true, updatedAt = now()) else it })
    }
}
