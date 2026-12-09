package io.github.missingus3r.alphasavings.logic

import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Expense
import io.github.missingus3r.alphasavings.data.ExpenseFreq
import io.github.missingus3r.alphasavings.data.ExpenseLists
import io.github.missingus3r.alphasavings.data.Payment
import io.github.missingus3r.alphasavings.data.PaymentStatus
import io.github.missingus3r.alphasavings.data.PricePoint
import io.github.missingus3r.alphasavings.data.Snapshot
import java.text.Collator
import java.util.Locale

/** Un gasto en un mes: paid = marcado como pagado (con el monto real); auto = débito automático que ya se cobró
 * (o se supone); due = manual de este mes, sin pagar; late = manual sin pagar y ya pasó el día (o el mes);
 * upcoming = todavía no toca; skipped = no se pagó ese mes (no cuenta). */
enum class EntryState { PAID, AUTO, DUE, LATE, UPCOMING, SKIPPED }

data class Entry(
    val expense: Expense,
    val month: String,
    /** Lo que cuenta: lo pagado o, si no hay registro, lo previsto. */
    val amount: Double,
    val currency: Currency,
    /** El precio previsto ese mes. */
    val expected: PricePoint,
    val state: EntryState,
    val payment: Payment?,
)

data class Totals(
    /** Lo que está en pesos y lo que está en dólares, cada uno en su moneda. */
    val uyu: Double = 0.0,
    val usd: Double = 0.0,
    /** Todo pasado a pesos y todo pasado a dólares. */
    val inUYU: Double = 0.0,
    val inUSD: Double = 0.0,
    /** En pesos: lo ya pagado (o cobrado) y lo que falta. */
    val paid: Double = 0.0,
    val pending: Double = 0.0,
    /** En pesos: lo manual que ya se tendría que haber pagado (parte de `pending`). */
    val late: Double = 0.0,
    val count: Int = 0,
)

data class MonthRow(val month: String, val totals: Totals)

/** Una parte de un total: `value` en pesos, `share` de 0 a 1. */
data class Share(val key: String, val value: Double, val count: Int, val share: Double)

data class TopExpense(val expense: Expense, val value: Double)

/** Lo que se ofrece al cargar un gasto: tipos y tarjetas o cuentas. */
data class ExpenseChoices(val categories: List<String>, val paidWith: List<String>) {
    operator fun get(kind: Expenses.ListKind) = if (kind == Expenses.ListKind.CATEGORIES) categories else paidWith
}

/**
 * Gastos recurrentes: en qué meses toca cada uno, cuánto (con el precio que regía ese mes), si ya se pagó,
 * totales por moneda y métricas. Todo puro, calco de `expenses.ts` del escritorio (sus pruebas están copiadas
 * en `ExpensesTest.kt`): si cambia uno, cambiar el otro.
 */
object Expenses {
    val MONTHS = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
    val MONTHS_SHORT = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

    /** Tipos de fábrica (se puede escribir otro). */
    val CATEGORIES = listOf(
        "Servicios", "Suscripciones", "IA", "Nube y dominios", "Transporte", "Préstamos y tarjetas", "Seguros",
        "Educación", "Salud", "Vivienda", "Impuestos", "Bancos y comisiones", "Otros",
    )

    const val LISTS_ID = "listas"

    private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("es"))
    private fun cmp(a: String, b: String) = collator.compare(a, b)

    // ---- Listas de tipos y de tarjetas o cuentas.

    enum class ListKind { CATEGORIES, PAID_WITH }

    private fun fieldOf(e: Expense, kind: ListKind) = if (kind == ListKind.CATEGORIES) e.category else e.paidWith

    private fun uniq(xs: List<String>): List<String> {
        val seen = HashSet<String>()
        return xs.map { it.trim() }.filter { it.isNotEmpty() && seen.add(it.lowercase()) }
    }

    fun listsDoc(snap: Snapshot): ExpenseLists? = snap.expenseLists.firstOrNull { it.id == LISTS_ID && !it.deleted }

    /**
     * La lista guardada (sin guardar todavía: los tipos de fábrica) más lo que ya usa algún gasto, así nunca
     * falta una opción que está en uso.
     */
    fun listsOf(snap: Snapshot): ExpenseChoices {
        val doc = listsDoc(snap)
        val live = snap.expenses.filter { !it.deleted }
        return ExpenseChoices(
            categories = uniq((doc?.categories ?: CATEGORIES) + live.map { it.category }),
            paidWith = uniq((doc?.paidWith ?: emptyList()) + live.map { it.paidWith }),
        )
    }

    /** Los gastos (no borrados) que usan ese tipo o esa tarjeta. */
    fun usersOf(snap: Snapshot, kind: ListKind, value: String): List<Expense> =
        snap.expenses.filter { !it.deleted && fieldOf(it, kind).trim().lowercase() == value.trim().lowercase() }

    /** La lista con un elemento más (si no estaba) o uno menos. */
    fun listWith(list: List<String>, value: String, add: Boolean): List<String> {
        val v = value.trim()
        return if (add) uniq(list + v) else list.filter { it.lowercase() != v.lowercase() }
    }

    // ---- Meses "AAAA-MM".

    fun monthOf(iso: String) = iso.take(7)
    private fun idx(m: String) = m.substring(0, 4).toInt() * 12 + m.substring(5, 7).toInt() - 1
    private fun ofIdx(i: Int) = "${Math.floorDiv(i, 12)}-${(Math.floorMod(i, 12) + 1).toString().padStart(2, '0')}"
    fun addMonths(m: String, n: Int) = ofIdx(idx(m) + n)
    fun monthNum(m: String) = m.substring(5, 7).toInt()
    private val MONTH_RE = Regex("^\\d{4}-(0[1-9]|1[0-2])$")
    fun isMonth(m: String?): Boolean = m != null && MONTH_RE.matches(m)

    /** "diciembre 2026" o "dic 2026". */
    fun monthLabel(m: String, short: Boolean = false) = (if (short) MONTHS_SHORT else MONTHS)[monthNum(m) - 1] + " " + m.take(4)

    /** Los meses de `from` a `to`, incluidos. */
    fun monthsBetween(from: String, to: String): List<String> = (idx(from)..idx(to)).map { ofIdx(it) }

    /** El día en que se cobra, del texto del día: "10" → 10, "18-20" → 20 (el último). Sin número, null. */
    fun dueDay(day: String?): Int? =
        Regex("\\d+").findAll(day.orEmpty()).mapNotNull { it.value.toIntOrNull() }.filter { it in 1..31 }.lastOrNull()

    // ---- Precios.

    /** Los precios, del más viejo al más nuevo (sin historial: el monto actual desde siempre). */
    fun pricesOf(e: Expense): List<PricePoint> {
        val ps = e.prices.filter { isMonth(it.from) }.sortedBy { it.from }
        return ps.ifEmpty { listOf(PricePoint(e.from, e.amount, e.currency)) }
    }

    /** El precio que regía en el mes. */
    fun priceAt(e: Expense, month: String): PricePoint {
        val ps = pricesOf(e)
        var p = ps[0]
        for (x in ps) if (x.from <= month) p = x
        return p
    }

    /** Historial con un precio nuevo que rige desde `from` (lo de antes queda igual). */
    fun withPrice(e: Expense, amount: Double, currency: Currency, from: String): List<PricePoint> {
        val before = pricesOf(e).filter { it.from < from }
        return if (before.isNotEmpty()) before + PricePoint(from, amount, currency)
        else listOf(PricePoint(if (e.from.isNotEmpty() && e.from < from) e.from else from, amount, currency))
    }

    // ---- En qué meses toca.

    fun applies(e: Expense, month: String): Boolean {
        if (e.deleted) return false
        if (isMonth(e.from) && month < e.from) return false
        if (isMonth(e.until) && month > e.until!!) return false
        return when (e.freq) {
            ExpenseFreq.ONCE -> month == e.from
            ExpenseFreq.EVENTUAL -> monthNum(month) in e.months
            ExpenseFreq.MONTHLY -> e.months.isEmpty() || monthNum(month) in e.months
        }
    }

    /** «Todos los meses», «Mensual: ene, jul», «Una vez, marzo 2027»… */
    fun freqLabel(e: Expense): String {
        val months = e.months.sorted()
        val names = months.joinToString(", ") { MONTHS_SHORT[it - 1] }
        return when (e.freq) {
            ExpenseFreq.ONCE -> "Una vez, " + (if (isMonth(e.from)) monthLabel(e.from) else "sin mes")
            ExpenseFreq.EVENTUAL -> when {
                months.size == 1 -> "Una vez al año, en ${MONTHS[months[0] - 1]}"
                months.isNotEmpty() -> "Eventual: $names"
                else -> "Eventual, sin meses"
            }
            ExpenseFreq.MONTHLY -> if (months.isEmpty() || months.size == 12) "Todos los meses" else "Mensual: $names"
        }
    }

    /** Cuántas veces se paga en un año (para pasarlo a «por mes»). */
    fun timesPerYear(e: Expense): Int = when {
        e.freq == ExpenseFreq.ONCE -> 0
        e.freq == ExpenseFreq.MONTHLY && e.months.isEmpty() -> 12
        else -> e.months.size
    }

    /** Dado de baja: tenía fin y ya pasó. */
    fun isEnded(e: Expense, month: String): Boolean = isMonth(e.until) && e.until!! < month

    // ---- Cada gasto en un mes.

    fun paymentId(expenseId: String, month: String) = "$expenseId:$month"

    fun paymentOf(snap: Snapshot, expenseId: String, month: String): Payment? =
        snap.payments.firstOrNull { it.id == paymentId(expenseId, month) && !it.deleted }

    fun isSettled(s: EntryState) = s == EntryState.PAID || s == EntryState.AUTO

    /** `today` es la fecha ISO de hoy ("2026-12-09"). */
    fun entryOf(snap: Snapshot, e: Expense, month: String, today: String): Entry {
        val expected = priceAt(e, month)
        val payment = paymentOf(snap, e.id, month)
        if (payment?.status == PaymentStatus.PAID) return Entry(e, month, payment.amount, payment.currency, expected, EntryState.PAID, payment)
        if (payment?.status == PaymentStatus.SKIPPED) return Entry(e, month, 0.0, expected.currency, expected, EntryState.SKIPPED, payment)
        val cur = monthOf(today)
        val day = today.substring(8, 10).toInt()
        val due = dueDay(e.day)
        val state = when {
            month < cur -> if (e.auto) EntryState.AUTO else EntryState.LATE
            month > cur -> EntryState.UPCOMING
            e.auto -> if (due == null || due <= day) EntryState.AUTO else EntryState.UPCOMING
            else -> if (due != null && due < day) EntryState.LATE else EntryState.DUE
        }
        return Entry(e, month, expected.amount, expected.currency, expected, state, null)
    }

    private val byDay = Comparator<Entry> { a, b ->
        val d = (dueDay(a.expense.day) ?: 99) - (dueDay(b.expense.day) ?: 99)
        if (d != 0) d else cmp(a.expense.name, b.expense.name)
    }

    /** Los gastos que tocan en el mes, por día. */
    fun entries(snap: Snapshot, month: String, today: String): List<Entry> =
        snap.expenses.filter { applies(it, month) }.map { entryOf(snap, it, month, today) }.sortedWith(byDay)

    fun entriesBetween(snap: Snapshot, from: String, to: String, today: String): List<Entry> =
        monthsBetween(from, to).flatMap { entries(snap, it, today) }

    // ---- Totales.

    fun totals(list: List<Entry>, rate: Double): Totals {
        var uyu = 0.0; var usd = 0.0; var paid = 0.0; var pending = 0.0; var late = 0.0; var count = 0
        for (x in list) {
            if (x.state == EntryState.SKIPPED) continue
            if (x.currency == Currency.USD) usd += x.amount else uyu += x.amount
            val pesos = Calc.convert(x.amount, x.currency, Currency.UYU, rate)
            if (isSettled(x.state)) paid += pesos else pending += pesos
            if (x.state == EntryState.LATE) late += pesos
            count++
        }
        return Totals(
            uyu = uyu, usd = usd,
            inUYU = uyu + Calc.convert(usd, Currency.USD, Currency.UYU, rate),
            inUSD = usd + Calc.convert(uyu, Currency.UYU, Currency.USD, rate),
            paid = paid, pending = pending, late = late, count = count,
        )
    }

    /** El primer mes con gastos (para el histórico). */
    fun firstMonth(snap: Snapshot): String? =
        snap.expenses.filter { !it.deleted && isMonth(it.from) }.map { it.from }.minOrNull()

    fun history(snap: Snapshot, from: String, to: String, today: String, rate: Double): List<MonthRow> =
        monthsBetween(from, to).map { MonthRow(it, totals(entries(snap, it, today), rate)) }

    /** Suma en pesos agrupada (por tipo, por tarjeta…), de mayor a menor. */
    fun groupBy(list: List<Entry>, rate: Double, key: (Entry) -> String): List<Share> {
        val values = LinkedHashMap<String, Double>()
        val ids = HashMap<String, MutableSet<String>>()
        for (x in list) {
            if (x.state == EntryState.SKIPPED) continue
            val k = key(x)
            values[k] = (values[k] ?: 0.0) + Calc.convert(x.amount, x.currency, Currency.UYU, rate)
            ids.getOrPut(k) { HashSet() }.add(x.expense.id)
        }
        val sum = values.values.sum()
        return values.map { (k, v) -> Share(k, v, ids[k]!!.size, if (sum > 0) v / sum else 0.0) }
            .sortedWith { a, b -> b.value.compareTo(a.value).takeIf { it != 0 } ?: cmp(a.key, b.key) }
    }

    fun categoryOf(e: Expense) = e.category.trim().ifEmpty { "Sin tipo" }
    fun paidWithOf(e: Expense) = e.paidWith.trim().ifEmpty { "Sin definir" }

    /**
     * Lugar fijo de cada tipo en la paleta (los 7 que más pesan en un año; el resto va gris). Depende de los
     * gastos y no del mes que se mira: así un tipo no cambia de color al moverse.
     */
    fun categorySlots(snap: Snapshot, rate: Double, slots: Int = 7): Map<String, Int> {
        val year = LinkedHashMap<String, Double>()
        for (e in snap.expenses) {
            if (e.deleted) continue
            val per = if (e.freq == ExpenseFreq.ONCE) 1 else timesPerYear(e)
            val k = categoryOf(e)
            year[k] = (year[k] ?: 0.0) + Calc.convert(e.amount, e.currency, Currency.UYU, rate) * per
        }
        val order = year.entries.sortedWith { a, b -> b.value.compareTo(a.value).takeIf { it != 0 } ?: cmp(a.key, b.key) }.map { it.key }
        return order.take(slots).withIndex().associate { (i, k) -> k to i }
    }

    /** Lo que pesa cada gasto en el período, en pesos, de mayor a menor. */
    fun topExpenses(list: List<Entry>, rate: Double, n: Int = 5): List<TopExpense> {
        val m = LinkedHashMap<String, TopExpense>()
        for (x in list) {
            if (x.state == EntryState.SKIPPED) continue
            val g = m[x.expense.id] ?: TopExpense(x.expense, 0.0)
            m[x.expense.id] = g.copy(value = g.value + Calc.convert(x.amount, x.currency, Currency.UYU, rate))
        }
        return m.values.sortedByDescending { it.value }.take(n)
    }
}
