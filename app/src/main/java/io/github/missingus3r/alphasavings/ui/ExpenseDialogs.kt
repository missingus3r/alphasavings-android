package io.github.missingus3r.alphasavings.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Expense
import io.github.missingus3r.alphasavings.data.ExpenseForm
import io.github.missingus3r.alphasavings.data.ExpenseFreq
import io.github.missingus3r.alphasavings.data.PaymentStatus
import io.github.missingus3r.alphasavings.data.Snapshot
import io.github.missingus3r.alphasavings.data.Store
import io.github.missingus3r.alphasavings.logic.Calc
import io.github.missingus3r.alphasavings.logic.EntryState
import io.github.missingus3r.alphasavings.logic.Expenses as X

/** Rótulo chico arriba de un control. */
@Composable
private fun FieldLabel(text: String) {
    Text(text, color = LocalPalette.current.muted, fontSize = 13.sp)
}

@Composable
private fun FieldHint(text: String, error: Boolean = false) {
    val p = LocalPalette.current
    Text(text, color = if (error) p.down else p.muted, fontSize = 12.sp)
}

/**
 * Elegir de una lista que se puede editar (tipos o tarjetas): se toca para elegir, «+ Agregar» suma uno y
 * «Quitar…» muestra una ✕ en cada uno. Si algún gasto usa el que se quita, pregunta antes: esos gastos quedan
 * «Sin tipo» o «Sin definir». Sin `onChange` es solo para administrar la lista.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ListPicker(
    snap: Snapshot, store: Store, kind: X.ListKind, value: String?, onChange: ((String) -> Unit)?, none: String, placeholder: String,
) {
    val p = LocalPalette.current
    var adding by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(onChange == null) }
    var asking by remember { mutableStateOf<String?>(null) }
    val items = X.listsOf(snap)[kind]
    fun users(v: String) = X.usersOf(snap, kind, v).size
    fun add() {
        val v = text.trim()
        if (v.isEmpty()) return
        val same = items.find { it.equals(v, ignoreCase = true) }
        if (same == null) store.addListItem(kind, v)
        onChange?.invoke(same ?: v)
        text = ""
        adding = false
    }
    fun remove(v: String) {
        if (users(v) > 0 && asking != v) { asking = v; return }
        asking = null
        store.removeListItem(kind, v)
        if (value?.trim().equals(v, ignoreCase = true)) onChange?.invoke("")
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (onChange != null && !editing) Chip(none, value.isNullOrBlank()) { onChange("") }
            items.forEach { v ->
                if (editing) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(p.muted.copy(alpha = 0.15f))
                            .clickable { remove(v) }.padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)) {
                        Text(v, fontSize = 13.sp, color = p.text, maxLines = 1)
                        Spacer(Modifier.width(6.dp))
                        Text("✕", fontSize = 13.sp, color = p.down, fontWeight = FontWeight.Bold)
                    }
                } else Chip(v, value?.trim().equals(v, ignoreCase = true)) { onChange?.invoke(v) }
            }
            if (!adding) Chip("+ Agregar", false) { adding = true }
            if (onChange != null) {
                Text(if (editing) "Listo" else "Quitar…", fontSize = 13.sp, color = p.accentText, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { editing = !editing; asking = null }
                        .padding(horizontal = 8.dp, vertical = 6.dp))
            }
        }
        if (adding) {
            OutlinedTextField(text, { text = it }, singleLine = true, placeholder = { Text(placeholder) }, modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                TextButton(onClick = { adding = false; text = "" }) { Text("Cancelar") }
                TextButton(enabled = text.isNotBlank(), onClick = { add() }) { Text("Agregar") }
            }
        }
        asking?.let { v ->
            val n = users(v)
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(p.down.copy(alpha = 0.12f)).padding(10.dp)) {
                Text("«$v» lo ${if (n == 1) "usa 1 gasto" else "usan $n gastos"}: si lo quitás, ${if (n == 1) "queda" else "quedan"} «$none».",
                    fontSize = 13.sp, color = p.text)
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { asking = null }) { Text("Cancelar") }
                    TextButton(onClick = { remove(v) }) { Text("Quitar igual", color = p.down) }
                }
            }
        }
    }
}

/** Mes y año en español ("AAAA-MM"; con `optional`, vacío = esa opción, p. ej. «Sin fin»). */
@Composable
private fun MonthPick(value: String, today: String, optional: String? = null, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    val ok = X.isMonth(value)
    val m = if (ok) X.monthNum(value) else null
    val y = if (ok) value.take(4).toInt() else today.take(4).toInt()
    fun set(month: Int?, year: Int) = onChange(if (month == null) "" else "$year-${month.toString().padStart(2, '0')}")
    var menu by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box {
            Text((m?.let { X.MONTHS[it - 1].replaceFirstChar { c -> c.uppercase() } } ?: optional ?: "Elegí") + "  ▾",
                fontSize = 15.sp, color = p.text,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(p.muted.copy(alpha = 0.15f))
                    .clickable { menu = true }.padding(horizontal = 12.dp, vertical = 9.dp))
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                if (optional != null) DropdownMenuItem(text = { Text(optional) }, onClick = { set(null, y); menu = false })
                X.MONTHS.forEachIndexed { i, n ->
                    DropdownMenuItem(text = { Text(n.replaceFirstChar { it.uppercase() }) }, onClick = { set(i + 1, y); menu = false })
                }
            }
        }
        if (m != null) {
            Spacer(Modifier.width(6.dp))
            IconButton(onClick = { if (y > 2000) set(m, y - 1) }) { Icon(ChevronLeft, "Año anterior", tint = p.accentText) }
            Text("$y", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            IconButton(onClick = { if (y < 2100) set(m, y + 1) }) { Icon(ChevronRight, "Año siguiente", tint = p.accentText) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MonthChips(value: List<Int>, onChange: (List<Int>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        X.MONTHS_SHORT.forEachIndexed { i, n ->
            val m = i + 1
            Chip(n, m in value) { onChange(if (m in value) value - m else (value + m).sorted()) }
        }
    }
}

@Composable
private fun <T> Seg(options: List<Pair<T, String>>, value: T, onChange: (T) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, (v, l) ->
            SegmentedButton(selected = value == v, onClick = { onChange(v) }, icon = {}, colors = segColors(),
                shape = SegmentedButtonDefaults.itemShape(i, options.size)) { Text(l, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

@Composable
private fun CheckRow(checked: Boolean, onChange: (Boolean) -> Unit, title: String, hint: String? = null) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { onChange(!checked) }) {
        Checkbox(checked, onChange, colors = CheckboxDefaults.colors(checkedColor = p.accent, checkmarkColor = p.onAccent))
        Column {
            Text(title, color = p.text, fontSize = 14.sp)
            if (hint != null) Text(hint, color = p.muted, fontSize = 12.sp)
        }
    }
}

private val CURRENCIES = listOf(Currency.UYU to "Pesos ($)", Currency.USD to "Dólares (US$)")

/** Crear o editar un gasto. Guarda, borra y da de baja directo en la tienda. */
@Composable
fun ExpenseDialog(
    old: Expense?, snap: Snapshot, store: Store, rate: Double, viewMonth: String, today: String,
    onDismiss: () -> Unit, onDeleted: () -> Unit,
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val thisMonth = X.monthOf(today)
    var name by remember { mutableStateOf(old?.name ?: "") }
    var day by remember { mutableStateOf(old?.day ?: "") }
    var category by remember { mutableStateOf(old?.category ?: (if ("Servicios" in X.listsOf(snap).categories) "Servicios" else "")) }
    var amountText by remember { mutableStateOf(old?.let { Calc.number(it.amount) } ?: "") }
    var cur by remember { mutableStateOf(old?.currency ?: Currency.UYU) }
    var approx by remember { mutableStateOf(old?.approx ?: false) }
    var auto by remember { mutableStateOf(old?.auto ?: true) }
    var paidWith by remember { mutableStateOf(old?.paidWith ?: "") }
    var freq by remember { mutableStateOf(old?.freq ?: ExpenseFreq.MONTHLY) }
    var allMonths by remember { mutableStateOf(old == null || old.freq != ExpenseFreq.MONTHLY || old.months.isEmpty()) }
    var months by remember { mutableStateOf(old?.months?.takeIf { it.isNotEmpty() } ?: listOf(X.monthNum(viewMonth))) }
    var from by remember { mutableStateOf(old?.from?.takeIf { it.isNotEmpty() } ?: viewMonth) }
    var until by remember { mutableStateOf(old?.until ?: "") }
    var priceFrom by remember { mutableStateOf(thisMonth) }
    var note by remember { mutableStateOf(old?.note ?: "") }
    var err by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf(false) }
    // Los números de este diálogo no se ocultan con el ojito (como los demás diálogos de carga).
    val amount = Calc.parseAmount(amountText)
    val priceChanged = old != null && (amount != old.amount || cur != old.currency)
    val ended = old != null && X.isEnded(old, thisMonth)

    fun save() {
        val a = amount
        if (name.isBlank()) { err = "Poné qué es."; return }
        if (a == null || a < 0) { err = "El monto no es válido."; return }
        if (!X.isMonth(from)) { err = if (freq == ExpenseFreq.ONCE) "Elegí el mes." else "Elegí desde qué mes."; return }
        val every = freq == ExpenseFreq.MONTHLY && allMonths
        val ms = if (every) emptyList() else months
        if (freq != ExpenseFreq.ONCE && !every && ms.isEmpty()) { err = "Elegí al menos un mes."; return }
        val u = if (freq == ExpenseFreq.ONCE) from else until.ifEmpty { null }
        if (u != null && !X.isMonth(u)) { err = "El mes de fin no es válido."; return }
        if (u != null && u < from) { err = "El fin tiene que ser después del comienzo."; return }
        if (priceChanged && !X.isMonth(priceFrom)) { err = "Elegí desde qué mes rige el monto nuevo."; return }
        store.saveExpense(old?.id, ExpenseForm(
            name = name.trim(), category = category.trim(), amount = a, currency = cur, approx = approx, auto = auto,
            paidWith = paidWith.trim(), day = day.trim(), freq = freq, months = if (freq == ExpenseFreq.ONCE) emptyList() else ms,
            from = from, until = u, note = note.trim(),
        ), priceFrom)
        onDismiss()
    }

    TrackModal()

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.modalBorder(),
        containerColor = p.card,
        title = { Text(if (old == null) "Nuevo gasto" else "Editar gasto") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Qué es") }, placeholder = { Text("UTE, Spotify, nafta…") },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(day, { day = it }, label = { Text("Día del mes") }, placeholder = { Text("10, o 18-20") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Opcional. Con un rango cuenta el último día") })
                FieldLabel("Tipo")
                ListPicker(snap, store, X.ListKind.CATEGORIES, category, { category = it }, "Sin tipo", "Nuevo tipo")
                OutlinedTextField(amountText, { amountText = it }, label = { Text("Monto") }, placeholder = { Text("1.500") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                if (amount != null) FieldHint("= " + Calc.money(Calc.convert(amount, cur, cur.other(), rate), cur.other()) + " al dólar de hoy")
                Seg(CURRENCIES, cur) { cur = it }
                CheckRow(approx, { approx = it }, "Es aproximado", "Se muestra con ~ (nafta, la tarjeta…)")
                if (priceChanged) {
                    FieldLabel("El monto nuevo rige desde")
                    MonthPick(priceFrom, today) { priceFrom = it }
                    FieldHint("Los meses de antes quedan con el monto que tenían")
                }
                FieldLabel("Cómo se paga")
                Seg(listOf(true to "Automático", false to "Manual"), auto) { auto = it }
                FieldHint(if (auto) "Débito o cobro automático: se da por pagado al llegar el día" else "Lo pagás vos: lo marcás como pagado cada mes")
                FieldLabel("Con qué tarjeta o cuenta")
                ListPicker(snap, store, X.ListKind.PAID_WITH, paidWith, { paidWith = it }, "Sin definir", "Tarjeta OCA, PayPal…")
                FieldLabel("Cada cuánto")
                Seg(listOf(ExpenseFreq.MONTHLY to "Mensual", ExpenseFreq.EVENTUAL to "Eventual", ExpenseFreq.ONCE to "Una vez"), freq) { freq = it }
                when (freq) {
                    ExpenseFreq.MONTHLY -> {
                        CheckRow(allMonths, { allMonths = it }, "Todos los meses")
                        if (!allMonths) MonthChips(months) { months = it }
                    }
                    ExpenseFreq.EVENTUAL -> {
                        FieldLabel("En qué meses se paga")
                        MonthChips(months) { months = it }
                        FieldHint("Una vez al año: elegí un solo mes")
                    }
                    ExpenseFreq.ONCE -> {}
                }
                if (freq == ExpenseFreq.ONCE) {
                    FieldLabel("Mes")
                    MonthPick(from, today) { from = it }
                } else {
                    FieldLabel("Desde")
                    MonthPick(from, today) { from = it }
                    FieldHint("Desde qué mes cuenta en el histórico")
                    FieldLabel("Hasta")
                    MonthPick(until, today, optional = "Sin fin") { until = it }
                }
                OutlinedTextField(note, { note = it }, label = { Text("Notas (opcional)") }, placeholder = { Text("Número de cliente, qué incluye…") },
                    minLines = 2, maxLines = 5, modifier = Modifier.fillMaxWidth())
                if (old != null) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(onClick = { confirmDelete = true }) { Text("Borrar", color = p.down) }
                        if (old.freq != ExpenseFreq.ONCE) TextButton(onClick = {
                            store.endExpense(old.id, if (ended) null else thisMonth)
                            Toast.makeText(ctx, if (ended) "Vuelve a contar." else "Dado de baja: cuenta hasta ${X.monthLabel(thisMonth)}.", Toast.LENGTH_SHORT).show()
                            onDismiss()
                        }) { Text(if (ended) "Volver a dar de alta" else "Dar de baja") }
                    }
                    if (old.freq != ExpenseFreq.ONCE) FieldHint(if (ended) "Vuelve a contar desde ya."
                        else "Dar de baja: deja de contar desde el mes que viene; lo de antes queda en el histórico.")
                }
                if (err.isNotEmpty()) Text(err, color = p.down, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        },
        confirmButton = { TextButton(onClick = { save() }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )

    if (confirmDelete && old != null) Confirm(
        "¿Borrar «${old.name}» y todo lo marcado en sus meses? Si solo lo dejaste de pagar, mejor «Dar de baja»: así queda en el histórico.",
        onYes = { confirmDelete = false; store.deleteExpense(old.id); onDeleted() },
        onNo = { confirmDelete = false },
    )
}

private fun stateLabel(s: EntryState) = when (s) {
    EntryState.PAID -> "Pagado"
    EntryState.AUTO -> "Cobrado automáticamente"
    EntryState.DUE -> "Falta pagar"
    EntryState.LATE -> "Atrasado"
    EntryState.UPCOMING -> "Todavía no se cobró"
    EntryState.SKIPPED -> "No se pagó este mes"
}

/** Un gasto en un mes: marcar pagado (con el monto real), que no se pagó, o volver a lo previsto. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExpenseMonthDialog(e: Expense, month: String, snap: Snapshot, store: Store, today: String, onDismiss: () -> Unit, onEdit: () -> Unit) {
    val p = LocalPalette.current
    val entry = X.entryOf(snap, e, month, today)
    val start = remember { entry }
    var amountText by remember { mutableStateOf(Calc.number(if (start.state == EntryState.SKIPPED) start.expected.amount else start.amount)) }
    var cur by remember { mutableStateOf(if (start.state == EntryState.SKIPPED) start.expected.currency else start.currency) }
    var note by remember { mutableStateOf(start.payment?.note ?: "") }
    var err by remember { mutableStateOf("") }
    fun pay() {
        val a = Calc.parseAmount(amountText)
        if (a == null || a < 0) { err = "El monto no es válido."; return }
        store.setPayment(e.id, month, PaymentStatus.PAID, a, cur, note)
        onDismiss()
    }
    val stateTone = when (entry.state) {
        EntryState.PAID, EntryState.AUTO -> p.up
        EntryState.LATE -> p.down
        else -> p.muted
    }

    TrackModal()

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.modalBorder(),
        containerColor = p.card,
        title = { Text("${e.name} · ${X.monthLabel(month)}", maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(p.muted.copy(alpha = 0.12f)).padding(8.dp)) {
                        Text("Previsto", color = p.muted, fontSize = 12.sp)
                        Text((if (e.approx) "~" else "") + Calc.money(entry.expected.amount, entry.expected.currency), fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
                    }
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(p.muted.copy(alpha = 0.12f)).padding(8.dp)) {
                        Text("Se paga", color = p.muted, fontSize = 12.sp)
                        Text(if (e.auto) "Automático" else "Manual", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text(X.paidWithOf(e) + (if (e.day.isNotBlank()) ", día ${e.day}" else ""), color = p.muted, fontSize = 12.sp, maxLines = 2)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Estado: ", color = p.muted, fontSize = 13.sp)
                    StatePill(stateLabel(entry.state), stateTone)
                }
                entry.payment?.takeIf { it.status == PaymentStatus.PAID }?.let { paid ->
                    Text("Marcado el " + java.time.Instant.ofEpochMilli(paid.at).atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(DATE) + ".",
                        color = p.muted, fontSize = 12.sp)
                }
                OutlinedTextField(amountText, { amountText = it }, label = { Text("Monto pagado") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth(),
                    supportingText = { Text("Si vino distinto, poné lo que se pagó de verdad") })
                Seg(CURRENCIES, cur) { cur = it }
                OutlinedTextField(note, { note = it }, label = { Text("Nota (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (entry.state != EntryState.SKIPPED) TextButton(onClick = {
                        store.setPayment(e.id, month, PaymentStatus.SKIPPED, 0.0, cur, note); onDismiss()
                    }) { Text("No se pagó este mes") }
                    if (entry.payment != null) TextButton(onClick = { store.clearPayment(e.id, month); onDismiss() }) { Text("Volver a lo previsto") }
                    TextButton(onClick = onEdit) { Text("Editar el gasto") }
                }
                if (err.isNotEmpty()) Text(err, color = p.down, fontWeight = FontWeight.Bold, fontSize = 14.sp)
            }
        },
        confirmButton = { TextButton(onClick = { pay() }) { Text(if (entry.state == EntryState.PAID) "Guardar" else "Marcar pagado") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Administrar las dos listas desde la pestaña: tipos de gasto y tarjetas o cuentas. */
@Composable
fun ExpenseListsDialog(snap: Snapshot, store: Store, onDismiss: () -> Unit) {
    val p = LocalPalette.current
    TrackModal()
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.modalBorder(),
        containerColor = p.card,
        title = { Text("Tipos y tarjetas") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FieldLabel("Tipos de gasto")
                ListPicker(snap, store, X.ListKind.CATEGORIES, null, null, "Sin tipo", "Nuevo tipo")
                FieldLabel("Tarjetas y cuentas con las que pagás")
                ListPicker(snap, store, X.ListKind.PAID_WITH, null, null, "Sin definir", "Tarjeta OCA, PayPal…")
                FieldHint("Tocá la ✕ para quitar uno. Si algún gasto lo usa, te pregunta antes y ese gasto queda sin tipo o sin tarjeta.")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Listo") } },
    )
}
