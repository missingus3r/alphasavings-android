package io.github.missingus3r.alphasavings.logic

import io.github.missingus3r.alphasavings.data.Account
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Goal
import io.github.missingus3r.alphasavings.data.Holding
import io.github.missingus3r.alphasavings.data.StockQuote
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
    /** En el reparto secuencial: es la meta que se está llenando ahora (la primera sin cumplir). */
    val filling: Boolean = false,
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

/** Cuentas de un mismo banco, juntas. `bank` es como está escrito en la primera. */
data class BankGroup(val key: String, val bank: String, val accounts: List<Account>)

/** Extender un plazo vencido: desde el vencimiento viejo, con el mismo plazo, sumando el interés. */
data class ExtendPlan(val interest: Double, val start: LocalDate, val end: LocalDate, val days: Long)

/** A dónde puede ir la plata al cerrar un plazo: la caja del mismo banco (si hay) y todas las de la misma moneda. */
data class CloseTargets(val preferred: Account?, val options: List<Account>)

/** Cuentas puras, sin Android: todo lo que muestra la app sale de acá. */
object Calc {
    const val DAYS_PER_MONTH = 365.25 / 12

    private fun live(ms: List<Movement>, accountId: String) =
        ms.filter { !it.deleted && it.accountId == accountId }.sortedWith(compareBy({ it.at }, { it.updatedAt }))

    fun balance(accountId: String, ms: List<Movement>): Double = live(ms, accountId).sumOf { it.amount }

    /** El último ingreso o retiro: los ajustes de saldo son correcciones y no cuentan. */
    fun lastChange(accountId: String, ms: List<Movement>): Change? {
        val list = live(ms, accountId)
        val idx = list.indexOfLast { it.kind != Movement.Kind.SET }
        if (idx < 0) return null
        val last = list[idx]
        val before = list.take(idx).sumOf { it.amount }
        val pct = if (abs(before) < 0.005) null else last.amount / before * 100
        return Change(last, before, pct)
    }

    /** Todos los movimientos de la cuenta, del más nuevo al más viejo, cada uno con su porcentaje. */
    fun history(accountId: String, ms: List<Movement>): List<Change> {
        var before = 0.0
        return live(ms, accountId).map { m ->
            val c = Change(m, before, if (abs(before) < 0.005 || m.kind == Movement.Kind.SET) null else m.amount / before * 100)
            before += m.amount
            c
        }.reversed()
    }

    private fun date(s: String?): LocalDate? = s?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /**
     * Plazo fijo: interés simple (tasa nominal anual) desde el inicio hasta hoy, sin pasar del
     * vencimiento. Inversión: compuesta (capitaliza cada día) o simple, desde el inicio. Caja de ahorro: no rinde.
     * Acciones: lo invertido y lo que valen hoy, cargados a mano en cada acción.
     */
    fun yieldOf(a: Account, ms: List<Movement>, today: LocalDate): Yield {
        val capital = balance(a.id, ms)
        val start = date(a.startDate) ?: date(java.time.Instant.ofEpochMilli(a.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString())!!
        val r = a.rate / 100
        if (isClosed(a)) return Yield(capital, 0.0, null, null)
        return when (a.kind) {
            Account.Kind.SAVINGS -> Yield(capital, 0.0, null, null)
            // Acciones: el capital es lo invertido y la ganancia, lo que valen hoy menos eso. Los movimientos no cuentan.
            Account.Kind.STOCKS -> {
                val invested = a.holdings.sumOf { it.invested }
                Yield(invested, a.holdings.sumOf { it.value } - invested, null, null)
            }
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
                val earned = if (isCompound(a)) capital * (Math.pow(1 + r / 365.0, days.toDouble()) - 1) else capital * r * days / 365.0
                Yield(capital, earned, null, null)
            }
        }
    }

    /** Inversión con interés compuesto: sin el dato (cuentas de antes) cuenta como compuesta. */
    fun isCompound(a: Account): Boolean = a.compound != false

    fun isClosed(a: Account): Boolean = a.closedAt != null

    /** Cuentas vivas en el orden de la lista (el manual; sin orden, por fecha de creación). */
    fun byOrder(accounts: List<Account>): List<Account> =
        accounts.filter { !it.deleted }.sortedWith(compareBy({ it.order ?: Int.MAX_VALUE }, { it.createdAt }))

    /** Plazos fijos que vencieron y todavía tienen plata: vivos, sin cerrar, con vencimiento hasta hoy. */
    fun expiredTerms(snap: Snapshot, today: LocalDate): List<Account> = byOrder(snap.accounts).filter { a ->
        val end = date(a.endDate)
        a.kind == Account.Kind.TERM && !isClosed(a) && end != null && !end.isAfter(today) && balance(a.id, snap.movements) > 0.005
    }

    /**
     * El plazo sigue vencido igual que cuando se abrió el diálogo (mismo vencimiento, sin cerrar, con plata).
     * Evita resolverlo dos veces con datos viejos (la PC ya lo extendió o lo cerró).
     */
    fun canResolve(snap: Snapshot, id: String, expectedEnd: String?, today: LocalDate): Boolean =
        expiredTerms(snap, today).any { it.id == id && it.endDate == expectedEnd }

    /** Metas atadas a una cuenta que se cierra: pasan a la cuenta a la que fue la plata. Devuelve solo las que cambian. */
    fun retargetGoals(goals: List<Goal>, fromId: String, toId: String): List<Goal> =
        goals.filter { !it.deleted && it.accountId == fromId }.map { it.copy(accountId = toId) }

    /** Una copia de la lista con el elemento `from` movido a `to` (fuera de rango: igual que antes). */
    fun <T> moveIn(list: List<T>, from: Int, to: Int): List<T> {
        if (from == to || from !in list.indices || to !in list.indices) return list
        return list.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** El orden a guardar al ordenar por bancos: banco por banco, cada uno con sus cuentas en el orden elegido. */
    fun flatOrder(banks: List<List<String>>): List<String> = banks.flatten()

    /** Nombre de banco comparable: sin espacios de más ni mayúsculas. */
    fun bankKey(bank: String): String = bank.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    /** Agrupa cuentas ya ordenadas por banco, en el orden en que aparece cada banco. */
    fun groupByBank(accounts: List<Account>): List<BankGroup> =
        accounts.groupBy { bankKey(it.bank) }.map { (key, list) -> BankGroup(key, list.first().bank.trim(), list) }

    /**
     * Si se resuelve tarde, el vencimiento propuesto salta de a plazos enteros hasta quedar después de hoy
     * (si no, al extender volvería a estar vencido). Sin fecha de inicio, el plazo se cuenta desde que se
     * creó la cuenta, igual que el interés.
     */
    fun extendPlan(a: Account, ms: List<Movement>, today: LocalDate): ExtendPlan {
        val start = date(a.endDate) ?: today
        val from = date(a.startDate) ?: java.time.Instant.ofEpochMilli(a.createdAt).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
        val days = max(1L, ChronoUnit.DAYS.between(from, start))
        var end = start.plusDays(days)
        if (!end.isAfter(today)) {
            val behind = ChronoUnit.DAYS.between(end, today) + 1
            end = end.plusDays(((behind + days - 1) / days) * days)
        }
        return ExtendPlan(yieldOf(a, ms, start).earned, start, end, days)
    }

    /** Los movimientos de una transferencia (el otro lado quedaría descuadrado) o de una cuenta cerrada no se tocan. */
    fun canEditMovement(m: Movement, a: Account): Boolean = m.transferId == null && !isClosed(a)

    fun closeTargets(snap: Snapshot, term: Account): CloseTargets {
        // Solo cajas: en un plazo fijo o una inversión la plata «rendiría» desde su fecha de inicio, de golpe.
        val options = byOrder(snap.accounts).filter { it.id != term.id && !isClosed(it) && it.currency == term.currency && it.kind == Account.Kind.SAVINGS }
        val preferred = options.firstOrNull { it.kind == Account.Kind.SAVINGS && bankKey(it.bank) == bankKey(term.bank) }
        return CloseTargets(preferred, options)
    }

    /**
     * Acciones con precio en vivo: el valor de cada una pasa a cantidad × precio, en la moneda de la cuenta
     * (`rate` = pesos por dólar; el precio de Yahoo viene en dólares o en pesos). Devuelve null si nada cambió
     * en más de un centavo, para no escribir de más.
     */
    fun liveHoldings(a: Account, prices: Map<String, StockQuote>, rate: Double): List<Holding>? {
        var changed = false
        val out = a.holdings.map { h ->
            val q = h.ticker?.let { prices[it] }
            if (!h.live || q == null) return@map h
            val from = quoteCurrency(q)
            val v = Math.round(convert(q.price * h.shares!!, from, a.currency, rate) * 100) / 100.0
            if (abs(v - h.value) >= 0.01) { changed = true; h.copy(value = v) } else h
        }
        return if (changed) out else null
    }

    private fun quoteCurrency(q: StockQuote) = if (q.currency.equals("UYU", ignoreCase = true)) Currency.UYU else Currency.USD

    /** Ganancia o pérdida del día de las acciones en vivo (contra el cierre anterior), en pesos, y su %. */
    data class DayChange(val uyu: Double, val pct: Double)

    /**
     * Suma, en pesos, cantidad × (precio − cierre anterior) de cada acción con precio en vivo de las cuentas
     * abiertas. El % es sobre lo que valían al cierre anterior. Null si no hay ninguna con los dos precios.
     */
    fun dayChange(accounts: List<Account>, prices: Map<String, StockQuote>, rate: Double): DayChange? {
        var change = 0.0
        var before = 0.0
        var any = false
        accounts.filter { !it.deleted && !isClosed(it) && it.kind == Account.Kind.STOCKS }.forEach { a ->
            a.holdings.filter { it.live }.forEach { h ->
                val q = prices[h.ticker] ?: return@forEach
                val prev = q.prevClose ?: return@forEach
                val from = quoteCurrency(q)
                if (from != Currency.UYU && rate <= 0) return@forEach
                val n = h.shares!!
                change += convert(n * (q.price - prev), from, Currency.UYU, rate)
                before += convert(n * prev, from, Currency.UYU, rate)
                any = true
            }
        }
        return if (any) DayChange(change, if (before > 0) change / before * 100 else 0.0) else null
    }

    /**
     * Cuánto cambió el total desde ayer (fin del día anterior), en pesos y en %: ingresos y retiros de hoy,
     * intereses del día y, en las acciones con precio en vivo, la diferencia contra el cierre anterior.
     * Las dos puntas se pasan a pesos con el dólar de hoy, así el tipo de cambio no mueve el resultado.
     * Null si ayer no había nada.
     */
    fun totalDayChange(snap: Snapshot, prices: Map<String, StockQuote>, rate: Double, today: LocalDate): DayChange? {
        val start = today.atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val before = snap.movements.filter { it.at < start }
        val yesterday = today.minusDays(1)
        var now = 0.0
        var prev = 0.0
        snap.accounts.filter { !it.deleted }.forEach { a ->
            now += convert(value(a, snap.movements, today), a.currency, Currency.UYU, rate)
            if (a.createdAt >= start) return@forEach
            // Una cuenta cerrada hoy ayer seguía abierta.
            val then = if (a.closedAt != null && a.closedAt >= start) a.copy(closedAt = null) else a
            val v = if (then.kind == Account.Kind.STOCKS) then.holdings.sumOf { h ->
                val q = h.ticker?.let { prices[it] }
                val pc = q?.prevClose
                if (h.live && q != null && pc != null && q.price > 0) h.value * pc / q.price else h.value
            } else value(then, before, yesterday)
            prev += convert(v, a.currency, Currency.UYU, rate)
        }
        if (prev <= 0.005) return null
        return DayChange(now - prev, (now - prev) / prev * 100)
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
    /** Piso del fondo, en % de su objetivo: por debajo, cada ingreso lo repone antes que a las metas. */
    @Volatile var floorPct: Double = 50.0

    /** Cómo se repartió un ingreso: a metas (cuota del mes y excedente) y al fondo. En pesos. */
    data class Split(val toGoals: Double, val toFund: Double)

    /** Resultado del reparto: el fondo, lo de cada meta (en pesos) y cómo se repartió cada ingreso. */
    data class Allocation(val fund: Double, val goals: Map<String, Double>, val splits: Map<String, Split>)

    /** Modos de reparto del saldo entre metas (Ajustes, `Settings.goalSplit`). */
    const val SPLIT_NONE = "NONE"
    const val SPLIT_SEQUENTIAL = "SEQUENTIAL"
    const val SPLIT_PERCENT = "PERCENT"

    private fun byPriority(goals: List<Goal>) = goals.filter { !it.deleted }
        .sortedWith(compareBy({ it.order ?: Int.MAX_VALUE }, { it.deadline }))

    /**
     * Metas que entran en el reparto por porcentaje: con el modo "PERCENT", todas; con "NONE", las que
     * tienen un % asignado; con "SEQUENTIAL", ninguna (ese modo reparte aparte, en [sequential]).
     */
    private fun pooled(snap: Snapshot) = when (snap.config.goalSplit) {
        SPLIT_PERCENT -> byPriority(snap.goals)
        SPLIT_SEQUENTIAL -> emptyList()
        else -> byPriority(snap.goals.filter { it.percent != null })
    }

    /**
     * Peso de cada meta en el reparto por porcentaje. Las que tienen % usan el suyo; las que no, se
     * reparten en partes iguales lo que falta para 100. Si nada suma, todas por igual.
     */
    internal fun weights(goals: List<Goal>): List<Double> {
        val assigned = goals.sumOf { it.percent ?: 0.0 }
        val without = goals.count { it.percent == null }
        val share = if (without > 0) max(0.0, 100.0 - assigned) / without else 0.0
        val w = goals.map { it.percent ?: share }
        return if (w.sum() <= 0) List(goals.size) { 1.0 } else w
    }

    /**
     * Reparto secuencial: lo disponible (el total menos el fondo de emergencia) llena las metas por
     * prioridad, cada una hasta su objetivo, y lo que sobra pasa a la siguiente. En pesos.
     * Devuelve lo de cada meta y cuál se está llenando (la primera que no llegó; null si todas llegaron).
     */
    fun sequential(snap: Snapshot, rate: Double, today: LocalDate, emergencyPct: Double): Pair<Map<String, Double>, String?> {
        var r = max(0.0, available(snap, Currency.UYU, rate, today, emergencyPct))
        val out = mutableMapOf<String, Double>()
        var filling: String? = null
        for (goal in byPriority(snap.goals)) {
            val tgt = max(0.0, convert(goal.target, goal.currency, Currency.UYU, rate))
            val x = minOf(r, tgt)
            out[goal.id] = x; r -= x
            if (filling == null && x < tgt - 0.005) filling = goal.id
        }
        return out to filling
    }

    /**
     * Reparto inteligente, recorriendo la historia en orden. Cada ingreso:
     *  1. si el fondo está por debajo del piso (`floorPct` % de su objetivo), lo repone hasta el piso;
     *  2. cubre la cuota del mes de cada meta, por prioridad (#1 primero);
     *  3. lo que sobra repone el fondo hasta su objetivo (`pct` % del total);
     *  4. el resto adelanta las metas, según su % (o en partes iguales si ninguna tiene).
     * Un retiro general baja fondo y metas en proporción; uno «del fondo», solo el fondo.
     * Con `today`, al final se cuadra con el total de las cuentas: lo que los movimientos no explican
     * (intereses, rendimientos) y, si hay metas con %, lo suelto (correcciones hacia arriba) completa el
     * fondo hasta su objetivo y el resto va a las metas según su %; si el total es menor, baja todo en
     * proporción. Con metas con %, no queda nada sin repartir.
     * Todo en pesos al dólar de hoy.
     */
    fun allocate(snap: Snapshot, rate: Double, pct: Double, floor: Double = floorPct, today: LocalDate? = null): Allocation {
        val cur = snap.accounts.filter { !it.deleted }.associate { it.id to it.currency }
        val goals = pooled(snap)
        val pctF = pct.coerceIn(0.0, 100.0) / 100
        val floorF = floor.coerceIn(0.0, 100.0) / 100
        var fund = 0.0
        val g = goals.associate { it.id to 0.0 }.toMutableMap()
        var loose = 0.0                     // plata que no es del fondo ni de ninguna meta
        var total = 0.0
        val given = mutableMapOf<String, Double>()   // cuota ya cubierta este mes, por meta
        var month = ""
        val splits = mutableMapOf<String, Split>()
        val weights = weights(goals)
        val wSum = weights.sum()

        fun takeProportional(x: Double) {
            val pool = fund + g.values.sum() + loose
            if (pool <= 0) return
            val f = (x / pool).coerceAtMost(1.0)
            fund -= fund * f; loose -= loose * f
            g.keys.forEach { g[it] = g[it]!! * (1 - f) }
        }

        snap.movements.filter { !it.deleted && it.transferId == null && cur.containsKey(it.accountId) }
            .sortedWith(compareBy({ it.at }, { it.updatedAt }))
            .forEach { m ->
                val v = convert(m.amount, cur[m.accountId]!!, Currency.UYU, rate)
                val day = java.time.Instant.ofEpochMilli(m.at).atZone(java.time.ZoneId.systemDefault()).toLocalDate()
                val ym = day.toString().take(7)
                if (ym != month) { month = ym; given.clear() }
                when {
                    m.kind == Movement.Kind.IN && v > 0 -> {
                        total += v
                        var r = v
                        val target = total * pctF
                        var toFund = 0.0
                        var toGoals = 0.0
                        // 1. piso del fondo
                        val toFloor = minOf(r, max(0.0, target * floorF - fund))
                        fund += toFloor; toFund += toFloor; r -= toFloor
                        // 2. cuota del mes por prioridad
                        for (goal in goals) {
                            if (r <= 0) break
                            val tgt = convert(goal.target, goal.currency, Currency.UYU, rate)
                            val deadline = runCatching { LocalDate.parse(goal.deadline) }.getOrDefault(day)
                            val months = max(1.0, ChronoUnit.DAYS.between(day, deadline) / DAYS_PER_MONTH)
                            val quota = max(0.0, tgt - g[goal.id]!!) / months
                            val need = max(0.0, quota - (given[goal.id] ?: 0.0))
                            val x = minOf(r, need)
                            g[goal.id] = g[goal.id]!! + x; given[goal.id] = (given[goal.id] ?: 0.0) + x
                            toGoals += x; r -= x
                        }
                        // 3. completar el fondo
                        val toTarget = minOf(r, max(0.0, target - fund))
                        fund += toTarget; toFund += toTarget; r -= toTarget
                        // 4. adelantar metas
                        if (r > 0) {
                            if (goals.isEmpty()) loose += r
                            else goals.forEachIndexed { i, goal -> g[goal.id] = g[goal.id]!! + r * weights[i] / wSum }
                            if (goals.isNotEmpty()) toGoals += r
                        }
                        splits[m.id] = Split(toGoals, toFund)
                    }
                    m.kind == Movement.Kind.OUT && m.fromEmergency -> {
                        val x = -v
                        total -= x
                        val fromFund = minOf(x, fund)
                        fund -= fromFund
                        if (x > fromFund) takeProportional(x - fromFund)
                    }
                    v < 0 -> { total += v; takeProportional(-v) }          // retiro general o corrección a la baja
                    v > 0 -> { total += v; loose += v }                     // corrección hacia arriba: no es un ingreso
                }
            }
        if (today != null) {
            val tu = Calc.total(snap, Currency.UYU, rate, today)   // `total` a secas es la variable local
            val extra = tu - (fund + g.values.sum() + loose)
            val diff = if (goals.isNotEmpty()) extra + loose else extra
            if (diff > 0) {
                // Sin metas con %, el fondo no pasa de su objetivo: lo demás queda libre (no hay a quién dárselo).
                val toFund = minOf(diff, max(0.0, tu * pctF - fund))
                fund += toFund
                val rest = diff - toFund
                if (rest > 0) goals.forEachIndexed { i, goal -> g[goal.id] = g[goal.id]!! + rest * weights[i] / wSum }
            } else if (diff < 0) {
                val pool = fund + g.values.sum()
                val f = if (pool > 0) ((pool + diff) / pool).coerceIn(0.0, 1.0) else 0.0
                fund *= f
                g.keys.forEach { g[it] = g[it]!! * f }
            }
        }
        return Allocation(max(0.0, fund), g, splits)
    }

    /** Fondo de emergencia hoy (no más que el total), en `to`. */
    fun emergency(snap: Snapshot, to: Currency, rate: Double, today: LocalDate, pct: Double): Double {
        if (pct <= 0) return 0.0
        val fundUyu = minOf(allocate(snap, rate, pct, today = today).fund, total(snap, Currency.UYU, rate, today))
        return convert(fundUyu, Currency.UYU, to, rate)
    }

    /** Cuánto le falta al fondo para llegar a su objetivo (`pct` % del total). */
    fun emergencyMissing(snap: Snapshot, to: Currency, rate: Double, today: LocalDate, pct: Double): Double {
        if (pct <= 0) return 0.0
        val target = total(snap, to, rate, today) * pct.coerceIn(0.0, 100.0) / 100
        return max(0.0, target - emergency(snap, to, rate, today, pct))
    }

    /** Lo que queda para las metas después de apartar el fondo de emergencia. */
    fun available(snap: Snapshot, to: Currency, rate: Double, today: LocalDate, emergencyPct: Double): Double =
        total(snap, to, rate, today) - emergency(snap, to, rate, today, emergencyPct)

    /** Suma de los porcentajes asignados a metas vivas (para avisar si pasa de 100). */
    fun assignedPercent(goals: List<Goal>): Double = goals.filter { !it.deleted }.sumOf { it.percent ?: 0.0 }

    fun goal(g: Goal, snap: Snapshot, rate: Double, today: LocalDate, emergencyPct: Double = 0.0): GoalStatus {
        // Con porcentaje: la parte de los ahorros disponibles que le toca. Sin porcentaje: como antes,
        // todo lo de su cuenta (o de todas).
        // Con %: lo que le tocó en el reparto. Sin %: todo lo de su cuenta (o de todas), como antes.
        // Con reparto secuencial: lo que le tocó en el orden de prioridad.
        val mode = snap.config.goalSplit
        var filling = false
        val saved = when {
            mode == SPLIT_SEQUENTIAL -> sequential(snap, rate, today, emergencyPct).let { (m, f) ->
                filling = f == g.id
                convert(m[g.id] ?: 0.0, Currency.UYU, g.currency, rate)
            }
            mode == SPLIT_PERCENT || g.percent != null ->
                convert(allocate(snap, rate, emergencyPct, today = today).goals[g.id] ?: 0.0, Currency.UYU, g.currency, rate)
            else -> total(snap, g.currency, rate, today, g.accountId)
        }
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
            filling = filling,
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

    /** Tiempo desde una fecha pasada: «3 meses y 2 semanas», «5 días», «hoy». Null sin fecha o si es futura. */
    fun timeSince(from: String?, today: LocalDate): String? {
        val d = from?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val days = ChronoUnit.DAYS.between(d, today)
        return when { days < 0 -> null; days == 0L -> "hoy"; else -> timeLeft(days) }
    }

    /** «hace 3 meses y 2 semanas» o «hoy» (vacío sin fecha). */
    fun agoLabel(from: String?, today: LocalDate): String =
        when (val t = timeSince(from, today)) { null -> ""; "hoy" -> "hoy"; else -> "hace $t" }

    /** Promedio ahorrado por mes desde `from` (total / meses). Null con menos de un mes o sin fecha. */
    fun monthlyAverage(total: Double, from: String?, today: LocalDate): Double? {
        val d = from?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val months = ChronoUnit.DAYS.between(d, today) / DAYS_PER_MONTH
        return if (months >= 1) total / months else null
    }
}
