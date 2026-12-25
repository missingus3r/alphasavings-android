package io.github.missingus3r.alphasavings.data

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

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
    /** Acciones: cada una con lo invertido y lo que vale hoy (los dos a mano). Vacío en los otros tipos. */
    val holdings: List<Holding> = emptyList(),
) : Synced {
    enum class Kind(val label: String) { SAVINGS("Caja de ahorro"), TERM("Plazo fijo"), INVEST("Inversión"), STOCKS("Acciones") }
}

/**
 * Una acción de una cuenta de tipo Acciones: `invested` es lo que se pagó y `value` lo que vale hoy, en la moneda de la
 * cuenta. Con `ticker` (símbolo de Yahoo, ej. AAPL) y `shares` (cuántas), el celular actualiza `value` solo con el precio
 * en vivo; sin ellos (Farmashop y la bolsa de Montevideo) se carga a mano.
 */
@Serializable
data class Holding(val name: String, val invested: Double, val value: Double, val ticker: String? = null, val shares: Double? = null) {
    val live get() = !ticker.isNullOrBlank() && (shares ?: 0.0) > 0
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
@OptIn(ExperimentalSerializationApi::class)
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
    /** Notas libres (las mismas que en el escritorio). Vacío no se escribe. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val note: String = "",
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
    /** Desde cuándo se ahorra ("AAAA-MM-DD"); lo pone el escritorio en Ajustes. Se guarda para no perderlo al reescribir. */
    val savingsStart: String? = null,
    /**
     * Cómo se reparte el saldo disponible entre las metas: "NONE" (cada meta sin % ve todo, como antes),
     * "SEQUENTIAL" (llena la #1, lo que sobra pasa a la #2…) o "PERCENT" (cada meta su %; las que no
     * tienen se reparten lo que queda). El mismo campo que usa el escritorio.
     */
    val goalSplit: String = "NONE",
    override val updatedAt: Long = 0,
    override val deleted: Boolean = false,
) : Synced

// ---- Gastos recurrentes: colecciones `gastos`, `gastos_pagos` y `gastos_listas`, las mismas del escritorio
// (mismos campos y valores por defecto que `model.rs`). Los campos que no conocemos van a `extra` y se
// vuelven a escribir tal cual (ver [Bson.keepExtra]).

enum class ExpenseFreq(val label: String) { MONTHLY("Mensual"), EVENTUAL("Eventual"), ONCE("Una sola vez") }

enum class PaymentStatus { PAID, SKIPPED }

/** Un precio que rige desde un mes ("AAAA-MM"): así el histórico no cambia cuando sube una suscripción. */
@Serializable
data class PricePoint(
    val from: String = "",
    val amount: Double = 0.0,
    val currency: Currency = Currency.UYU,
)

/** Un gasto recurrente: servicio, suscripción, préstamo… con cuándo se paga y con qué. */
@Serializable
data class Expense(
    override val id: String,
    val name: String = "",
    /** Tipo (texto libre): «Servicios», «Suscripciones»… */
    val category: String = "",
    /** El monto vigente (el último de `prices`). */
    val amount: Double = 0.0,
    val currency: Currency = Currency.UYU,
    /** Monto aproximado (nafta, la tarjeta…): se muestra con «~». */
    val approx: Boolean = false,
    /** true = débito automático; false = se paga a mano. */
    val auto: Boolean = false,
    /** Tarjeta o cuenta con la que se paga. */
    val paidWith: String = "",
    /** Día del mes como texto: "10", "18-20" (cuenta el último número). */
    val day: String = "",
    val freq: ExpenseFreq = ExpenseFreq.MONTHLY,
    /** Meses 1-12 en que se paga. Mensual sin meses = todos. */
    val months: List<Int> = emptyList(),
    /** Desde qué mes cuenta ("AAAA-MM"). */
    val from: String = "",
    /** Hasta qué mes, incluido (null = sigue). */
    val until: String? = null,
    val prices: List<PricePoint> = emptyList(),
    val note: String = "",
    val createdAt: Long = 0,
    override val updatedAt: Long = 0,
    override val deleted: Boolean = false,
    /** Campos que este teléfono no conoce: se conservan. */
    val extra: JsonObject = JsonObject(emptyMap()),
) : Synced

/** Lo que pasó con un gasto en un mes (`id` = "<gasto>:<AAAA-MM>"). Sin registro, vale lo previsto. */
@Serializable
data class Payment(
    override val id: String,
    val expenseId: String = "",
    /** "AAAA-MM". */
    val month: String = "",
    val status: PaymentStatus = PaymentStatus.PAID,
    val amount: Double = 0.0,
    val currency: Currency = Currency.UYU,
    /** Cuándo se marcó (ms). */
    val at: Long = 0,
    val note: String = "",
    override val updatedAt: Long = 0,
    override val deleted: Boolean = false,
    val extra: JsonObject = JsonObject(emptyMap()),
) : Synced

/** Tipos y tarjetas o cuentas que se ofrecen en Gastos: un solo documento, `id` = "listas". */
@Serializable
data class ExpenseLists(
    override val id: String = "listas",
    val categories: List<String> = emptyList(),
    val paidWith: List<String> = emptyList(),
    override val updatedAt: Long = 0,
    override val deleted: Boolean = false,
    val extra: JsonObject = JsonObject(emptyMap()),
) : Synced

@Serializable
data class Snapshot(
    val accounts: List<Account> = emptyList(),
    val movements: List<Movement> = emptyList(),
    val goals: List<Goal> = emptyList(),
    val settings: List<Settings> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val payments: List<Payment> = emptyList(),
    val expenseLists: List<ExpenseLists> = emptyList(),
) {
    /** Los ajustes vigentes (o los de fábrica si todavía no hay). */
    val config: Settings get() = settings.firstOrNull { it.id == "app" } ?: Settings()
}
