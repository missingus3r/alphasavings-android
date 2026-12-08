package io.github.missingus3r.alphasavings.logic

import io.github.missingus3r.alphasavings.data.Account
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Goal
import io.github.missingus3r.alphasavings.data.Movement
import io.github.missingus3r.alphasavings.data.Snapshot
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

/** Cambio del último movimiento de una cuenta. `percent` es sobre el saldo de antes (null si era 0). */
data class Change(val movement: Movement, val balanceBefore: Double, val percent: Double?)

data class GoalStatus(
    val goal: Goal,
    /** Ahorrado, en la moneda de la meta. */
    val saved: Double,
    val remaining: Double,
    val progress: Double,
    val daysLeft: Long,
    val perMonth: Double,
    val perWeek: Double,
    val reached: Boolean,
    val overdue: Boolean,
)

/** Lo que rinde un plazo fijo o una inversión al día de hoy. */
data class Yield(
    val capital: Double,
    /** Interés ganado hasta hoy. */
    val earned: Double,
    /** Plazo fijo: interés total al vencer. Inversión: null. */
    val atMaturity: Double?,
    /** Días hasta el vencimiento (plazo fijo), null si no tiene. */
    val daysToEnd: Long?,
) {
    val value get() = capital + earned
}

/** Cuentas puras, sin Android: todo lo que muestra la app sale de acá. */
object Calc {
    const val DAYS_PER_MONTH = 365.25 / 12

    private fun live(ms: List<Movement>, accountId: String) =
        ms.filter { !it.deleted && it.accountId == accountId }.sortedWith(compareBy({ it.at }, { it.updatedAt }))

    fun balance(accountId: String, ms: List<Movement>): Double = live(ms, accountId).sumOf { it.amount }

    fun lastChange(accountId: String, ms: List<Movement>): Change? {
        val list = live(ms, accountId)
        val last = list.lastOrNull() ?: return null
        val before = list.dropLast(1).sumOf { it.amount }
        val pct = if (abs(before) < 0.005) null else last.amount / before * 100
        return Change(last, before, pct)
    }

    /** Todos los movimientos de la cuenta, del más nuevo al más viejo, cada uno con su porcentaje. */
    fun history(accountId: String, ms: List<Movement>): List<Change> {
        var before = 0.0
        return live(ms, accountId).map { m ->
            val c = Change(m, before, if (abs(before) < 0.005) null else m.amount / before * 100)
            before += m.amount
            c
        }.reversed()
    }

    private fun date(s: String?): LocalDate? = s?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /**
     * Plazo fijo: interés simple (tasa nominal anual) desde el inicio hasta hoy, sin pasar del
     * vencimiento. Inversión: interés compuesto anual desde el inicio. Caja de ahorro: no rinde.
     */
    fun yieldOf(a: Account, ms: List<Movement>, today: LocalDate): Yield {
        val capital = balance(a.id, ms)
        val start = date(a.startDate) ?: date(java.time.Instant.ofEpochMilli(a.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString())!!
        val r = a.rate / 100
        return when (a.kind) {
            Account.Kind.SAVINGS -> Yield(capital, 0.0, null, null)
            Account.Kind.TERM -> {
                val end = date(a.endDate)
                val total = end?.let { ChronoUnit.DAYS.between(start, it).coerceAtLeast(0) }
                val elapsed = ChronoUnit.DAYS.between(start, today).coerceAtLeast(0).let { d -> total?.let { minOf(d, it) } ?: d }
                Yield(
                    capital,
                    capital * r * elapsed / 365.0,
                    total?.let { capital * r * it / 365.0 },
                    end?.let { ChronoUnit.DAYS.between(today, it) },
                )
            }
            Account.Kind.INVEST -> {
                val days = ChronoUnit.DAYS.between(start, today).coerceAtLeast(0)
                Yield(capital, capital * (Math.pow(1 + r, days / 365.0) - 1), null, null)
            }
        }
    }

    /** Lo que vale la cuenta hoy: capital más lo que rindió. */
    fun value(a: Account, ms: List<Movement>, today: LocalDate): Double = yieldOf(a, ms, today).value

    /** `rate` = pesos por dólar. */
    fun convert(amount: Double, from: Currency, to: Currency, rate: Double): Double = when {
        from == to -> amount
        from == Currency.USD -> amount * rate
        else -> amount / rate
    }

    fun total(snap: Snapshot, to: Currency, rate: Double, today: LocalDate, accountId: String? = null): Double =
        snap.accounts.filter { !it.deleted && (accountId == null || it.id == accountId) }
            .sumOf { convert(value(it, snap.movements, today), it.currency, to, rate) }

    /**
     * Cuánto falta y cuánto poner por mes o semana desde hoy: como `today` es el día de hoy, las
     * cuotas se recalculan solas a medida que pasa el tiempo. Con menos de un mes (o vencida) la
     * cuota es todo lo que falta.
     */
    fun goal(g: Goal, snap: Snapshot, rate: Double, today: LocalDate): GoalStatus {
        val saved = total(snap, g.currency, rate, today, g.accountId)
        val remaining = max(0.0, g.target - saved)
        val deadline = runCatching { LocalDate.parse(g.deadline) }.getOrDefault(today)
        val days = ChronoUnit.DAYS.between(today, deadline)
        val months = max(1.0, days / DAYS_PER_MONTH)
        val weeks = max(1.0, days / 7.0)
        return GoalStatus(
            goal = g,
            saved = saved,
            remaining = remaining,
            progress = if (g.target <= 0) 1.0 else (saved / g.target).coerceIn(0.0, 1.0),
            daysLeft = days,
            perMonth = remaining / months,
            perWeek = remaining / weeks,
            reached = remaining <= 0.0,
            overdue = days < 0 && remaining > 0.0,
        )
    }

    /** Acepta "1.234,5", "1,234.5", "1234,5", "1234.5" y "1.234" (miles). */
    fun parseAmount(text: String): Double? {
        val s = text.replace(Regex("[^0-9.,-]"), "")
        if (s.isEmpty() || s == "-") return null
        val normalized = when {
            ',' in s && '.' in s ->
                if (s.lastIndexOf(',') > s.lastIndexOf('.')) s.replace(".", "").replace(',', '.')
                else s.replace(",", "")
            ',' in s -> if (Regex("-?\\d{1,3}(,\\d{3})+").matches(s) && s.count { it == ',' } > 1) s.replace(",", "") else s.replace(',', '.')
            '.' in s -> if (Regex("-?\\d{1,3}(\\.\\d{3})+").matches(s)) s.replace(".", "") else s
            else -> s
        }
        return normalized.toDoubleOrNull()
    }

    private val symbols = DecimalFormatSymbols(Locale.forLanguageTag("es-UY")).apply {
        groupingSeparator = '.'
        decimalSeparator = ','
    }

    fun number(v: Double): String {
        val whole = abs(v - Math.round(v)) < 0.005
        return DecimalFormat(if (whole) "#,##0" else "#,##0.00", symbols).format(abs(v))
    }

    fun money(v: Double, c: Currency): String = (if (v < -0.004) "-" else "") + c.symbol + " " + number(v)

    fun signedMoney(v: Double, c: Currency): String = (if (v >= 0) "+" else "") + money(v, c)

    fun percent(p: Double): String =
        (if (p >= 0) "+" else "-") + DecimalFormat("0.0", symbols).format(abs(p)) + " %"

    /** "6 meses y 3 semanas", "12 días", "vencida hace 5 días". */
    fun timeLeft(days: Long): String {
        if (days < 0) return "vencida hace ${-days} ${if (days == -1L) "día" else "días"}"
        if (days == 0L) return "vence hoy"
        if (days < 14) return "$days ${if (days == 1L) "día" else "días"}"
        val months = (days / DAYS_PER_MONTH).toInt()
        val weeks = ((days - months * DAYS_PER_MONTH) / 7).toInt()
        val m = if (months == 0) "" else "$months ${if (months == 1) "mes" else "meses"}"
        val w = if (weeks == 0) "" else "$weeks ${if (weeks == 1) "semana" else "semanas"}"
        return listOf(m, w).filter { it.isNotEmpty() }.joinToString(" y ")
    }
}
