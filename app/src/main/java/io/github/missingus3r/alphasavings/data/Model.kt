package io.github.missingus3r.alphasavings.data

import kotlinx.serialization.Serializable

enum class Currency(val symbol: String, val label: String) {
    UYU("$", "Pesos"),
    USD("US$", "Dólares");

    fun other() = if (this == UYU) USD else UYU
}

/**
 * Todo lo que se guarda tiene `id`, `updatedAt` y `deleted`: la sincronización con Mongo se
 * queda con la versión más nueva de cada uno, y borrar es marcar `deleted` (si no, el otro lado
 * lo volvería a traer).
 */
sealed interface Synced {
    val id: String
    val updatedAt: Long
    val deleted: Boolean
}

/**
 * Una caja de ahorro, un plazo fijo o una inversión. El capital es la suma de sus movimientos; en
 * plazo fijo e inversión además rinde `rate` % anual desde `startDate` (el plazo fijo hasta
 * `endDate`, su vencimiento). Fechas ISO (2027-06-30).
 */
@Serializable
data class Account(
    override val id: String,
    val bank: String,
    val number: String,
    val currency: Currency,
    val createdAt: Long,
    override val updatedAt: Long,
    override val deleted: Boolean = false,
    val kind: Kind = Kind.SAVINGS,
    val rate: Double = 0.0,
    val startDate: String? = null,
    val endDate: String? = null,
) : Synced {
    enum class Kind(val label: String) { SAVINGS("Caja de ahorro"), TERM("Plazo fijo"), INVEST("Inversión") }
}

/** `amount` con signo: positivo ingresa, negativo saca. Un ajuste de saldo es la diferencia. */
@Serializable
data class Movement(
    override val id: String,
    val accountId: String,
    val amount: Double,
    val kind: Kind,
    val at: Long,
    val note: String = "",
    override val updatedAt: Long,
    override val deleted: Boolean = false,
) : Synced {
    enum class Kind { IN, OUT, SET }
}

/** `accountId` null = suma todas las cuentas. `deadline` es una fecha ISO (2027-06-30). */
@Serializable
data class Goal(
    override val id: String,
    val name: String,
    val target: Double,
    val currency: Currency,
    val deadline: String,
    val accountId: String? = null,
    val createdAt: Long,
    override val updatedAt: Long,
    override val deleted: Boolean = false,
) : Synced

@Serializable
data class Snapshot(
    val accounts: List<Account> = emptyList(),
    val movements: List<Movement> = emptyList(),
    val goals: List<Goal> = emptyList(),
)
