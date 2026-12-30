package io.github.missingus3r.alphasavings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import io.github.missingus3r.alphasavings.App
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Expense
import io.github.missingus3r.alphasavings.data.ExpenseFreq
import io.github.missingus3r.alphasavings.data.PaymentStatus
import io.github.missingus3r.alphasavings.data.Snapshot
import io.github.missingus3r.alphasavings.logic.Calc
import io.github.missingus3r.alphasavings.logic.Entry
import io.github.missingus3r.alphasavings.logic.EntryState
import io.github.missingus3r.alphasavings.logic.MonthRow
import io.github.missingus3r.alphasavings.logic.Share
import io.github.missingus3r.alphasavings.logic.Totals
import io.github.missingus3r.alphasavings.logic.Expenses as X
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Colores de los tipos de gasto, los mismos del escritorio (`CAT_LIGHT` / `CAT_DARK` de `themes.ts`): paleta
 * categórica validada para daltonismo, en orden fijo; la versión oscura va con los temas oscuros.
 */
val CAT_LIGHT = listOf(0xFF257DE0, 0xFFF47230, 0xFF00B894, 0xFFF2A600, 0xFFEE7FAC, 0xFF008A17, 0xFF6A4CE2).map { Color(it) }
val CAT_DARK = listOf(0xFF338CED, 0xFFE76624, 0xFF00A888, 0xFFD28E05, 0xFFE24D8B, 0xFF0AAC23, 0xFF9887EF).map { Color(it) }

/** El mes que se mira en Gastos ("AAAA-MM"; null = el de hoy). Sobrevive al cambiar de pestaña. */
object ExpUi {
    var month by mutableStateOf<String?>(null)
}

/** Qué diálogo de Gastos está abierto. `back`: a dónde se vuelve al cerrar. */
private sealed interface GOpen {
    data class Edit(val id: String?, val back: GOpen? = null) : GOpen
    data class Month(val id: String, val month: String) : GOpen
    data object Lists : GOpen
}

private enum class Filter(val label: String) { ALL("Todos"), PENDING("Falta pagar"), AUTO("Automáticos"), MANUAL("Manuales") }

private const val FOLD_PREF = "expensesFolded"

/** Monto con «~» si es aproximado (respeta el ojito). */
private fun amountOf(v: Double, c: Currency, approx: Boolean) = (if (approx && !Privacy.hidden) "~" else "") + secretMoney(v, c)
private fun otherOf(v: Double, c: Currency, rate: Double) = secretMoney(Calc.convert(v, c, c.other(), rate), c.other())
private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }

@Composable
fun GastosScreen(app: App, snap: Snapshot, rate: Double, rateAt: Long, today: LocalDate, pad: PaddingValues) {
    val p = LocalPalette.current
    val todayIso = today.toString()
    val now = X.monthOf(todayIso)
    val month = ExpUi.month ?: now
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()

    // Plegados: "month", "all", "metrics", "history" y "cat:<tipo>" (solo este teléfono, como en la PC).
    var folded by remember { mutableStateOf(app.prefs.getStringSet(FOLD_PREF, emptySet())!!.toSet()) }
    fun toggle(k: String) {
        folded = if (k in folded) folded - k else folded + k
        app.prefs.edit().putStringSet(FOLD_PREF, folded).apply()
    }
    var endedOpen by remember { mutableStateOf(app.prefs.getBoolean("endedExpensesOpen", false)) }
    var cat by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf(Filter.ALL) }
    var open by remember { mutableStateOf<GOpen?>(null) }

    val slots = remember(snap, rate) { X.categorySlots(snap, rate) }
    val palette = if (p.dark) CAT_DARK else CAT_LIGHT
    val catColor: (String) -> Color = { k -> slots[k]?.let { palette[it] } ?: p.muted }

    val year = month.take(4)
    val list = remember(snap, month, todayIso) { X.entries(snap, month, todayIso) }
    val t = X.totals(list, rate)
    val rows = remember(snap, year, todayIso, rate) { X.history(snap, "$year-01", "$year-12", todayIso, rate) }
    val yearList = remember(snap, year, todayIso) { X.entriesBetween(snap, "$year-01", "$year-12", todayIso) }
    val yt = X.totals(yearList, rate)
    // El promedio se saca entre los meses del año que tienen gastos (si se empezó en diciembre, no divide entre 12).
    val usedMonths = maxOf(1, rows.count { it.totals.count > 0 })
    val shown = list.filter { e ->
        (cat == null || X.categoryOf(e.expense) == cat) && when (filter) {
            Filter.ALL -> true
            Filter.PENDING -> e.state == EntryState.DUE || e.state == EntryState.LATE || e.state == EntryState.UPCOMING
            Filter.AUTO -> e.expense.auto
            Filter.MANUAL -> !e.expense.auto
        }
    }
    val pendingCount = list.count { it.state == EntryState.DUE || it.state == EntryState.LATE }
    val goTo: (String) -> Unit = { m -> ExpUi.month = m }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(key = "hero") { Hero(t, month, now, rate, goTo) }
        item(key = "facts") { Facts(t, yt, year, yt.inUYU / usedMonths, rate, rateAt, list, cat, catColor) { cat = if (cat == it) null else it } }

        // ---- El mes.
        item(key = "monthHead") {
            GHeader(cap(X.monthLabel(month)), "month" in folded, { toggle("month") },
                note = if (list.isNotEmpty()) "${list.size} gastos" + (if (pendingCount > 0) ", $pendingCount para pagar a mano" else "") else null) {
                IconButton(onClick = { open = GOpen.Edit(null) }) { Icon(Icons.Default.Add, "Nuevo gasto", tint = p.accentText) }
            }
        }
        if ("month" !in folded) {
            if (list.isEmpty()) item(key = "monthEmpty") { Hint("No hay gastos en ${X.monthLabel(month)}.") }
            else {
                item(key = "filters") { Filters(filter, { filter = it }, cat) { cat = null } }
                if (shown.isEmpty()) item(key = "noneShown") { Hint("Ninguno con ese filtro.") }
                items(shown, key = { "m" + it.expense.id }) { e ->
                    EntryRow(e, rate, now, catColor(X.categoryOf(e.expense)),
                        onPay = { app.store.setPayment(e.expense.id, e.month, PaymentStatus.PAID, e.amount, e.currency) }) {
                        open = GOpen.Month(e.expense.id, e.month)
                    }
                }
            }
        }

        // ---- Todos los gastos, por tipo.
        val live = snap.expenses.filter { !it.deleted }
        val active = live.filter { !X.isEnded(it, now) }
        val ended = live.filter { X.isEnded(it, now) }
        item(key = "allHead") {
            GHeader("Todos los gastos", "all" in folded, { toggle("all") },
                note = if (live.isNotEmpty()) "${active.size} vigentes, por tipo" else null) {
                TextButton(onClick = { open = GOpen.Lists }) { Text("Tipos y tarjetas", color = p.accentText, fontSize = 13.sp) }
                IconButton(onClick = { open = GOpen.Edit(null) }) { Icon(Icons.Default.Add, "Nuevo gasto", tint = p.accentText) }
            }
        }
        if ("all" !in folded) {
            if (live.isEmpty()) item(key = "allEmpty") {
                Hint("Cargá lo que pagás todos los meses o algunas veces al año: servicios, suscripciones, la cuota del auto. " +
                    "Para cada uno, el monto, la moneda, el día y con qué tarjeta o cuenta.")
            }
            val groups = active
                .sortedWith(compareBy<Expense>({ X.dueDay(it.day) ?: 99 }).thenBy(java.text.Collator.getInstance(Locale.forLanguageTag("es"))) { it.name })
                .groupBy { X.categoryOf(it) }.entries
                .sortedWith(compareBy({ slots[it.key] ?: 99 }, { it.key }))
            groups.forEach { (c, xs) ->
                val key = "cat:$c"
                item(key = "g$c") {
                    val perMonth = xs.sumOf { Calc.convert(it.amount, it.currency, Currency.UYU, rate) * X.timesPerYear(it) / 12 }
                    GroupHead(c, xs.size, perMonth, catColor(c), key in folded) { toggle(key) }
                }
                if (key !in folded) items(xs, key = { "x" + it.id }) { e ->
                    ExpenseRow(e, now, rate, catColor(X.categoryOf(e))) { open = GOpen.Edit(e.id) }
                }
            }
            if (ended.isNotEmpty()) {
                item(key = "endedHead") {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable {
                            endedOpen = !endedOpen
                            app.prefs.edit().putBoolean("endedExpensesOpen", endedOpen).apply()
                        }.padding(vertical = 6.dp)) {
                        Icon(if (endedOpen) ChevronUp else ChevronDown, null, tint = p.muted)
                        Spacer(Modifier.width(6.dp))
                        Text("Dados de baja (${ended.size})", color = p.muted, fontSize = 15.sp)
                    }
                }
                if (endedOpen) items(ended, key = { "z" + it.id }) { e ->
                    ExpenseRow(e, now, rate, catColor(X.categoryOf(e))) { open = GOpen.Edit(e.id) }
                }
            }
        }

        // ---- Métricas del año.
        item(key = "metricsHead") {
            GHeader("Métricas de $year", "metrics" in folded, { toggle("metrics") }, note = "todo pasado a pesos al dólar de hoy")
        }
        if ("metrics" !in folded) item(key = "metrics") {
            Metrics(year, month, now, rows, yearList, list, yt, usedMonths, rate, catColor, goTo)
        }

        // ---- Histórico.
        item(key = "historyHead") { GHeader("Histórico por mes", "history" in folded, { toggle("history") }, note = "tocá un mes para verlo") }
        if ("history" !in folded) item(key = "history") {
            val first = X.firstMonth(snap)
            if (first == null) Hint("Cuando cargues gastos, acá queda el total de cada mes.")
            else {
                val last = if (month > now) month else now
                HistoryTable(X.history(snap, first, last, todayIso, rate).reversed(), month, now) { m ->
                    goTo(m)
                    scope.launch { listState.animateScrollToItem(0) }
                }
            }
        }
    }

    when (val o = open) {
        null -> {}
        is GOpen.Edit -> {
            val old = o.id?.let { id -> snap.expenses.find { it.id == id && !it.deleted } }
            if (o.id != null && old == null) open = null
            else ExpenseDialog(old, snap, app.store, rate, month, todayIso,
                onDismiss = { open = o.back },
                onDeleted = { open = null })
        }
        is GOpen.Month -> {
            val e = snap.expenses.find { it.id == o.id && !it.deleted }
            if (e == null) open = null
            else ExpenseMonthDialog(e, o.month, snap, app.store, todayIso, onDismiss = { open = null },
                onEdit = { open = GOpen.Edit(e.id, back = o) })
        }
        GOpen.Lists -> ExpenseListsDialog(snap, app.store) { open = null }
    }
}

// ---- Arriba: el total del mes.

@Composable
private fun Hero(t: Totals, month: String, now: String, rate: Double, goTo: (String) -> Unit) {
    val p = LocalPalette.current
    val on = p.onAccent
    val big = secretMoney(t.inUYU, Currency.UYU)
    val bigSize = when { big.length <= 10 -> 42.sp; big.length <= 13 -> 36.sp; else -> 30.sp }
    val shade = lerp(p.accent, if (on == Color.White) Color.Black else Color.White, 0.18f)
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(p.accent, shade)))
        .padding(horizontal = 18.dp, vertical = 16.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { goTo(X.addMonths(month, -1)) }) { Icon(ChevronLeft, "Mes anterior", tint = on) }
                Text(cap(X.monthLabel(month)), color = on, fontWeight = FontWeight.Bold, fontSize = 17.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.weight(1f))
                IconButton(onClick = { goTo(X.addMonths(month, 1)) }) { Icon(ChevronRight, "Mes siguiente", tint = on) }
            }
            if (month != now) {
                Text("Volver a este mes", color = on, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.CenterHorizontally).clip(RoundedCornerShape(50)).background(on.copy(alpha = 0.15f))
                        .clickable { goTo(now) }.padding(horizontal = 12.dp, vertical = 4.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text("GASTOS DEL MES, TODO PASADO A PESOS", color = on.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            Text(big, color = on, fontSize = bigSize, fontWeight = FontWeight.ExtraBold, maxLines = 1, lineHeight = bigSize)
            Text(secretMoney(t.inUSD, Currency.USD) + " todo pasado a dólares", color = on, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill("Gastos en pesos", secretMoney(t.uyu, Currency.UYU), on, Modifier.weight(1f))
                Pill("Gastos en dólares", secretMoney(t.usd, Currency.USD), on, Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun Pill(label: String, value: String, on: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(on.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 8.dp)) {
        Text(label, color = on.copy(alpha = 0.75f), fontSize = 12.sp)
        Text(value, color = on, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Pagado y falta, el año, el dólar y la franja por tipo (tocar un tipo filtra la lista del mes). */
@Composable
private fun Facts(
    t: Totals, yt: Totals, year: String, avg: Double, rate: Double, rateAt: Long, list: List<Entry>,
    filter: String?, catColor: (String) -> Color, onFilter: (String) -> Unit,
) {
    val p = LocalPalette.current
    val cats = X.groupBy(list, rate) { X.categoryOf(it.expense) }
    GCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Fact("Ya pagado", secretMoney(t.paid, Currency.UYU), p.up)
            // En rojo solo si hay algo atrasado (lo automático que todavía no se cobró también falta).
            Fact("Falta pagar", secretMoney(t.pending, Currency.UYU), if (t.late > 0.5) p.down else p.text)
            if (t.late > 0.5) Text("Atrasado: " + secretMoney(t.late, Currency.UYU), color = p.down, fontSize = 12.sp)
            Fact("En $year", secretMoney(yt.inUYU, Currency.UYU), p.text)
            Fact("Promedio por mes", secretMoney(avg, Currency.UYU), p.text)
            Fact("Dólar", Calc.money(rate, Currency.UYU) + if (rateAt == 0L) " aprox." else "", p.muted)
            if (t.inUYU > 0.5) {
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))) {
                    cats.filter { it.value > 0 }.forEach { s ->
                        Box(Modifier.weight(s.value.toFloat()).fillMaxHeight()
                            .background(catColor(s.key).copy(alpha = if (filter != null && filter != s.key) 0.25f else 1f)))
                    }
                }
                Spacer(Modifier.height(6.dp))
                cats.forEach { s ->
                    val dim = filter != null && filter != s.key
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onFilter(s.key) }
                            .alpha(if (dim) 0.45f else 1f).padding(vertical = 5.dp)) {
                        Swatch(catColor(s.key))
                        Spacer(Modifier.width(8.dp))
                        Text(s.key, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                            fontWeight = if (filter == s.key) FontWeight.Bold else FontWeight.Normal)
                        Text(secretMoney(s.value, Currency.UYU), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Text("${Math.round(s.share * 100)} %", color = p.muted, fontSize = 13.sp, textAlign = TextAlign.End, modifier = Modifier.width(46.dp))
                    }
                }
                Text(if (filter == null) "Tocá un tipo para ver solo esos gastos." else "Tocá $filter de nuevo para ver todos.",
                    color = p.muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
internal fun Fact(label: String, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = LocalPalette.current.muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Text(value, color = color, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun Swatch(c: Color, size: Dp = 10.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(3.dp)).background(c))
}

/** Encabezado de sección: el título (y la flecha) pliega y despliega; a la derecha, los botones. */
@Composable
internal fun GHeader(title: String, folded: Boolean, onFold: () -> Unit, note: String? = null, actions: @Composable RowScope.() -> Unit = {}) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClick = onFold)) {
            Icon(if (folded) ChevronDown else ChevronUp, if (folded) "Desplegar" else "Plegar", tint = p.accentText)
            Spacer(Modifier.width(4.dp))
            Column {
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (note != null) Text(note, color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        actions()
    }
}

@Composable
internal fun Hint(text: String) {
    Text(text, color = LocalPalette.current.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 4.dp))
}

/** Tarjeta plana con una raya del color del tipo a la izquierda. */
@Composable
internal fun GCard(stripe: Color? = null, dim: Boolean = false, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Surface(
        color = p.card, shape = RoundedCornerShape(16.dp),
        border = if (p.card == p.bg) androidx.compose.foundation.BorderStroke(1.dp, p.muted.copy(alpha = 0.5f)) else null,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).alpha(if (dim) 0.55f else 1f)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
    ) {
        Box(Modifier.drawBehind { if (stripe != null) drawRect(stripe, size = Size(4.dp.toPx(), size.height)) }
            .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 12.dp)) { content() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Filters(filter: Filter, onFilter: (Filter) -> Unit, cat: String?, onClearCat: () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Filter.entries.forEach { f -> Chip(f.label, filter == f) { onFilter(f) } }
        if (cat != null) Chip("$cat ✕", true, onClearCat)
    }
}

/** Opción para tocar (la elegida, con el acento). */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalPalette.current
    Text(text, fontSize = 13.sp, color = if (selected) p.onAccent else p.text, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(if (selected) p.accent else p.muted.copy(alpha = 0.15f))
            .clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp))
}

/** Etiqueta de estado: letras del tema sobre un tinte del color. */
@Composable
fun StatePill(text: String, tone: Color) {
    val p = LocalPalette.current
    Text(text, fontSize = 12.sp, color = p.text, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(tone.copy(alpha = 0.18f))
            .border(1.dp, tone.copy(alpha = 0.6f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp))
}

private fun shortDate(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate().format(SHORT)

/** Columna del día: el número que cuenta y, si se escribió un rango, el texto. */
@Composable
private fun DayCell(day: String) {
    val p = LocalPalette.current
    val due = X.dueDay(day)
    Column(Modifier.width(38.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(due?.toString() ?: "—", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (due == null) p.muted else p.text)
        if (Regex("\\D").containsMatchIn(day.trim())) Text(day.trim(), fontSize = 10.sp, color = p.muted, maxLines = 1)
    }
}

@Composable
private fun EntryRow(e: Entry, rate: Double, now: String, color: Color, onPay: () -> Unit, onOpen: () -> Unit) {
    val p = LocalPalette.current
    val ex = e.expense
    val differs = e.state == EntryState.PAID && (e.amount != e.expected.amount || e.currency != e.expected.currency)
    GCard(stripe = color, dim = e.state == EntryState.SKIPPED, onClick = onOpen) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                DayCell(ex.day)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(ex.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Swatch(color, 8.dp)
                        Spacer(Modifier.width(5.dp))
                        Text(X.categoryOf(ex) + (if (ex.freq != ExpenseFreq.MONTHLY || ex.months.isNotEmpty()) " · " + X.freqLabel(ex) else ""),
                            color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text((if (ex.auto) "Automático" else "Manual") + " · " + X.paidWithOf(ex), color = p.muted, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CurrencyTag(e.currency, small = true)
                        Spacer(Modifier.width(6.dp))
                        Text(amountOf(e.amount, e.currency, ex.approx && e.state != EntryState.PAID), fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
                    }
                    Text(if (differs) "previsto " + secretMoney(e.expected.amount, e.expected.currency) else otherOf(e.amount, e.currency, rate),
                        color = p.muted, fontSize = 12.sp, maxLines = 1)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
                val due = X.dueDay(ex.day)
                when (e.state) {
                    EntryState.PAID -> StatePill("Pagado el " + shortDate(e.payment!!.at), p.up)
                    EntryState.AUTO -> StatePill("Cobrado", p.up)
                    EntryState.SKIPPED -> StatePill("No se pagó", p.muted)
                    EntryState.UPCOMING -> StatePill(if (due != null && e.month == now) "Se cobra el $due" else "Más adelante", p.muted)
                    EntryState.DUE, EntryState.LATE -> {
                        if (e.state == EntryState.LATE) StatePill("Atrasado", p.down)
                        Text("Marcar pagado", color = p.onAccent, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(p.accent).clickable(onClick = onPay)
                                .padding(horizontal = 12.dp, vertical = 5.dp))
                    }
                }
            }
        }
    }
}

// ---- Todos los gastos.

@Composable
private fun GroupHead(cat: String, count: Int, perMonth: Double, color: Color, folded: Boolean, onToggle: () -> Unit) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggle).padding(vertical = 4.dp)) {
        Icon(if (folded) ChevronDown else ChevronUp, if (folded) "Mostrar" else "Plegar", tint = p.muted, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Swatch(color)
        Spacer(Modifier.width(8.dp))
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(cat, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Spacer(Modifier.width(6.dp))
            Text("$count", color = p.muted, fontSize = 13.sp)
        }
        Spacer(Modifier.width(8.dp))
        Text(secretMoney(perMonth, Currency.UYU) + " por mes", color = p.muted, fontSize = 13.sp)
    }
}

@Composable
private fun ExpenseRow(e: Expense, now: String, rate: Double, color: Color, onOpen: () -> Unit) {
    val p = LocalPalette.current
    val notYet = X.isMonth(e.from) && e.from > now
    val times = X.timesPerYear(e)
    GCard(stripe = color, dim = X.isEnded(e, now), onClick = onOpen) {
        Row(verticalAlignment = Alignment.Top) {
            DayCell(e.day)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(e.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(X.freqLabel(e) + (if (notYet) " · empieza en " + X.monthLabel(e.from) else "") +
                    (if (X.isMonth(e.until) && e.freq != ExpenseFreq.ONCE) " · hasta " + X.monthLabel(e.until!!) else ""),
                    color = p.muted, fontSize = 12.sp)
                Text((if (e.auto) "Automático" else "Manual") + " · " + X.paidWithOf(e), color = p.muted, fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (e.note.isNotBlank()) Text(e.note, color = p.muted, fontSize = 12.sp, fontStyle = FontStyle.Italic, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CurrencyTag(e.currency, small = true)
                    Spacer(Modifier.width(6.dp))
                    Text(amountOf(e.amount, e.currency, e.approx), fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1)
                }
                Text(otherOf(e.amount, e.currency, rate), color = p.muted, fontSize = 12.sp, maxLines = 1)
                Text(if (times > 0) secretMoney(Calc.convert(e.amount, e.currency, Currency.UYU, rate) * times / 12, Currency.UYU) + " por mes" else "una vez",
                    color = p.muted, fontSize = 12.sp, maxLines = 1)
            }
        }
    }
}

// ---- Métricas.

@Composable
private fun Metrics(
    year: String, month: String, now: String, rows: List<MonthRow>, yearList: List<Entry>, monthList: List<Entry>,
    yt: Totals, months: Int, rate: Double, catColor: (String) -> Color, goTo: (String) -> Unit,
) {
    val p = LocalPalette.current
    var byYear by remember { mutableStateOf(true) }
    val list = if (byYear) yearList else monthList
    val used = rows.filter { it.totals.count > 0 }
    val top = used.maxByOrNull { it.totals.inUYU }
    val low = used.minByOrNull { it.totals.inUYU }
    GCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("Total del año", secretMoney(yt.inUYU, Currency.UYU), secretMoney(yt.inUSD, Currency.USD), Modifier.weight(1f))
                Stat("Promedio por mes" + if (months < 12) " ($months ${if (months == 1) "mes" else "meses"} con gastos)" else "",
                    secretMoney(yt.inUYU / months, Currency.UYU), secretMoney(yt.inUSD / months, Currency.USD), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("Mes más caro", top?.let { secretMoney(it.totals.inUYU, Currency.UYU) } ?: "—", top?.let { X.monthLabel(it.month) } ?: "", Modifier.weight(1f))
                Stat("Mes más barato", low?.let { secretMoney(it.totals.inUYU, Currency.UYU) } ?: "—", low?.let { X.monthLabel(it.month) } ?: "", Modifier.weight(1f))
            }
            YearChart(rows, month, now, rate, goTo)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf(false to cap(X.monthLabel(month)), true to "Todo $year").forEachIndexed { i, (v, l) ->
                    SegmentedButton(selected = byYear == v, onClick = { byYear = v }, icon = {}, colors = segColors(),
                        shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(l, fontSize = 13.sp, maxLines = 1) }
                }
            }
            ShareList("Por tipo", X.groupBy(list, rate) { X.categoryOf(it.expense) }, catColor)
            ShareList("Por tarjeta o cuenta", X.groupBy(list, rate) { X.paidWithOf(it.expense) })
            ShareList("Automático o manual", X.groupBy(list, rate) { if (it.expense.auto) "Automático" else "Manual" })
            ShareList("Fijos o eventuales", X.groupBy(list, rate) {
                if (it.expense.freq == ExpenseFreq.MONTHLY && it.expense.months.isEmpty()) "Todos los meses" else "Algunos meses"
            })
            val sum = X.totals(list, rate).inUYU
            ShareList("Los que más pesan", X.topExpenses(list, rate, 6).map { Share(it.expense.name, it.value, 1, if (sum > 0) it.value / sum else 0.0) },
                noCount = true)
        }
    }
}

@Composable
internal fun Stat(label: String, value: String, sub: String, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(p.muted.copy(alpha = 0.1f)).padding(10.dp)) {
        Text(label, color = p.muted, fontSize = 12.sp, maxLines = 2)
        Text(value, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub.isNotEmpty()) Text(sub, color = p.muted, fontSize = 12.sp, maxLines = 1)
    }
}

/** Los 12 meses: pesos y dólares (pasados a pesos) apilados. El mes elegido marcado; lo que viene, más claro. */
@Composable
private fun YearChart(rows: List<MonthRow>, month: String, now: String, rate: Double, goTo: (String) -> Unit) {
    val p = LocalPalette.current
    val max = maxOf(1.0, rows.maxOfOrNull { it.totals.inUYU } ?: 0.0)
    val chartH = 130.dp
    val sel = rows.find { it.month == month }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(verticalAlignment = Alignment.CenterVertically) { Swatch(currencyColor(Currency.UYU)); Spacer(Modifier.width(5.dp)); Text("En pesos", fontSize = 12.sp, color = p.muted) }
            Row(verticalAlignment = Alignment.CenterVertically) { Swatch(currencyColor(Currency.USD)); Spacer(Modifier.width(5.dp)); Text("En dólares (pasados a pesos)", fontSize = 12.sp, color = p.muted) }
        }
        Text("Más claro: lo que viene (previsto). Tocá una barra para ir a ese mes.", fontSize = 12.sp, color = p.muted)
        if (sel != null) {
            Text(cap(X.monthLabel(sel.month)) + (if (sel.month > now) " (previsto)" else "") + ": " + secretMoney(sel.totals.inUYU, Currency.UYU) +
                " · " + secretMoney(sel.totals.uyu, Currency.UYU) + " en pesos y " + secretMoney(sel.totals.usd, Currency.USD) + " en dólares",
                fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth().height(chartH + 22.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            rows.forEach { r ->
                val isSel = r.month == month
                val future = r.month > now
                val usdPart = Calc.convert(r.totals.usd, Currency.USD, Currency.UYU, rate)
                val uyuPart = r.totals.uyu
                Column(
                    Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(6.dp))
                        .background(if (isSel) p.accent.copy(alpha = 0.16f) else Color.Transparent)
                        .clickable { goTo(r.month) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.height(chartH).fillMaxWidth().padding(horizontal = 3.dp).alpha(if (future) 0.45f else 1f),
                        verticalArrangement = Arrangement.Bottom) {
                        val h = { v: Double -> (chartH.value * (v / max)).toFloat().dp }
                        if (usdPart > 0) Box(Modifier.fillMaxWidth().height(h(usdPart)).clip(RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(currencyColor(Currency.USD)))
                        if (uyuPart > 0) Box(Modifier.fillMaxWidth().height(h(uyuPart))
                            .clip(if (usdPart > 0) RoundedCornerShape(0.dp) else RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp))
                            .background(currencyColor(Currency.UYU)))
                    }
                    Text(X.MONTHS_SHORT[X.monthNum(r.month) - 1], fontSize = 11.sp, maxLines = 1,
                        color = if (isSel) p.accentText else p.muted, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

@Composable
internal fun ShareList(title: String, items: List<Share>, color: ((String) -> Color)? = null, noCount: Boolean = false) {
    val p = LocalPalette.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        if (items.isEmpty()) Text("Nada en este período.", color = p.muted, fontSize = 13.sp)
        items.forEach { s ->
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (color != null) { Swatch(color(s.key)); Spacer(Modifier.width(6.dp)) }
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Text(s.key, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (!noCount) { Spacer(Modifier.width(6.dp)); Text("${s.count}", color = p.muted, fontSize = 12.sp) }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(secretMoney(s.value, Currency.UYU), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("${Math.round(s.share * 100)} %", color = p.muted, fontSize = 12.sp, textAlign = TextAlign.End, modifier = Modifier.width(44.dp))
                }
                Box(Modifier.padding(top = 3.dp).fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(p.muted.copy(alpha = 0.15f))) {
                    Box(Modifier.fillMaxWidth(s.share.toFloat().coerceIn(0f, 1f)).fillMaxHeight().clip(RoundedCornerShape(3.dp))
                        .background(color?.invoke(s.key) ?: p.accent))
                }
            }
        }
    }
}

// ---- Histórico.

@Composable
private fun HistoryTable(rows: List<MonthRow>, month: String, now: String, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    val widths = listOf(118.dp, 96.dp, 88.dp, 100.dp, 92.dp, 96.dp, 96.dp)
    val heads = listOf("Mes", "En pesos", "En dólares", "Total en $", "Total en US$", "Pagado", "Falta")
    GCard {
        Column(Modifier.horizontalScroll(rememberScrollState()).width(IntrinsicSize.Max)) {
            Row(Modifier.padding(vertical = 4.dp)) {
                heads.forEachIndexed { i, h ->
                    Text(h, color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(widths[i]),
                        textAlign = if (i == 0) TextAlign.Start else TextAlign.End)
                }
            }
            rows.forEach { r ->
                val t = r.totals
                val cells = listOf(
                    X.monthLabel(r.month) to p.text,
                    secretMoney(t.uyu, Currency.UYU) to p.text,
                    secretMoney(t.usd, Currency.USD) to p.text,
                    secretMoney(t.inUYU, Currency.UYU) to p.text,
                    secretMoney(t.inUSD, Currency.USD) to p.text,
                    secretMoney(t.paid, Currency.UYU) to p.up,
                    secretMoney(t.pending, Currency.UYU) to (if (t.late > 0.5) p.down else p.text),
                )
                Row(Modifier.widthIn(min = 1.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (r.month == month) p.accent.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { onPick(r.month) }.alpha(if (r.month > now) 0.6f else 1f).padding(vertical = 7.dp)) {
                    cells.forEachIndexed { i, (v, c) ->
                        Text(v, color = c, fontSize = 13.sp, maxLines = 1, modifier = Modifier.width(widths[i]),
                            fontWeight = if (i == 3) FontWeight.Bold else FontWeight.Normal,
                            textAlign = if (i == 0) TextAlign.Start else TextAlign.End)
                    }
                }
            }
        }
    }
}

val ChevronLeft = svgIcon("Anterior", "M15.41,7.41L14,6l-6,6 6,6 1.41,-1.41L10.83,12z")
val ChevronRight = svgIcon("Siguiente", "M10,6L8.59,7.41 13.17,12l-4.58,4.59L10,18l6,-6z")

/** Recibo (el ícono «Receipt» de Material), para la pestaña Gastos. */
val ReceiptIcon = svgIcon("Gastos", "M18,17H6v-2h12v2zM18,13H6v-2h12v2zM18,9H6V7h12v2zM3,22l1.5,-1.5L6,22l1.5,-1.5L9,22l1.5,-1.5L12,22l1.5,-1.5L15,22l1.5,-1.5L18,22l1.5,-1.5L21,22V2l-1.5,1.5L18,2l-1.5,1.5L15,2l-1.5,1.5L12,2l-1.5,1.5L9,2L7.5,3.5L6,2L4.5,3.5L3,2v20z")
