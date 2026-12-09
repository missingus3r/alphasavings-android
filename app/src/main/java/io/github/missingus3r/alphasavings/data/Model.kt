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
    /** Lugar en la lista (se cambia arrastrando). null = por fecha de creación. */
    val order: Int? = null,
    /** Inversión: true = interés compuesto (se capitaliza cada día); false = simple. null = compuesto (cuentas de antes). */
    val compound: Boolean? = null,
    /** Cuenta cerrada (ms): no se borra, queda en «Cerradas» con su historial y saldo 0. */
    val closedAt: Long? = null,
) : Synced {
    enum class Kind(val label: String) { SAVINGS("Caja de ahorro"), TERM("Plazo fijo"), INVEST("Inversión") }
}

/**
 * `amount` con signo: positivo ingresa, negativo saca. Un ajuste de saldo (`SET`) es la diferencia:
 * corrige el monto sin contar como ingreso ni retiro (no aparece como «Último» ni lleva porcentaje).
 */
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
    /** Retiro que sale del fondo de emergencia: baja solo el fondo, no lo de las metas. */
    val fromEmergency: Boolean = false,
    /** Los dos lados de una transferencia (sale de una cuenta, entra a otra) comparten este id. El reparto los ignora. */
    val transferId: String? = null,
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
    /** Prioridad (1 = la primera). Es también el orden en pantalla; se cambia arrastrando. */
    val order: Int? = null,
    /**
     * Porcentaje de los ahorros disponibles (lo que queda después del fondo de emergencia) que va a
     * esta meta. null = cuenta todo lo de [accountId] (o todas las cuentas), como antes.
     */
    val percent: Double? = null,
) : Synced

/**
 * Ajustes que viajan con los datos (colección `ajustes`, un solo documento `_id` = "app"): el fondo
 * de emergencia y su piso. Lo visual (tema, ojito, plegados) es de cada teléfono.
 */
@Serializable
data class Settings(
    override val id: String = "app",
    val emergencyPct: Double = 0.0,
    val floorPct: Double = 50.0,
    override val updatedAt: Long = 0,
    override val deleted: Boolean = false,
) : Synced

@Serializable
data class Snapshot(
    val accounts: List<Account> = emptyList(),
    val movements: List<Movement> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val settings: List<Settings> = emptyList(),
) {
    /** Los ajustes vigentes (o los de fábrica si todavía no hay). */
    val config: Settings get() = settings.firstOrNull { it.id == "app" } ?: Settings()
}
