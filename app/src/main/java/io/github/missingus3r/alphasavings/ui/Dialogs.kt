package io.github.missingus3r.alphasavings.ui

import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.Surface
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.missingus3r.alphasavings.data.Account
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Goal
import io.github.missingus3r.alphasavings.data.Holding
import io.github.missingus3r.alphasavings.data.Movement
import io.github.missingus3r.alphasavings.data.Snapshot
import io.github.missingus3r.alphasavings.logic.Calc
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

/** Bancos y billeteras de Uruguay para elegir con un toque (se puede escribir cualquier otro). */
private val BANKS = listOf(
    "BROU", "Itaú", "Santander", "Scotiabank", "BBVA", "HSBC", "Heritage", "Bandes", "BHU",
    "Prex", "Mercado Pago", "Midinero", "OCA Blue", "Ripio",
)

/** Acciones para elegir con un toque y su símbolo de Yahoo (null = sin precio en vivo); cualquier otra se escribe a mano. */
private val STOCKS = listOf("Farmashop" to null, "Apple" to "AAPL", "Nvidia" to "NVDA", "Microsoft" to "MSFT",
    "Tesla" to "TSLA", "Amazon" to "AMZN", "Google" to "GOOGL", "Meta" to "META")

/** Forma de un símbolo de bolsa (AMD, VOO, BRK-B), ya pasado a mayúsculas. Si tiene esta forma se pregunta a Yahoo si existe. */
private val TICKER = Regex("^[A-Z0-9][A-Z0-9.\\-^=]{0,9}$")

/** Una acción mientras se edita: los montos como texto, tal cual se escriben. */
private data class HoldingDraft(val name: String, val invested: String, val value: String, val ticker: String? = null, val shares: String = "")

/** Opción elegida con el color de acento (el gris por defecto no se distinguía). */
@Composable
fun segColors(): SegmentedButtonColors {
    val p = LocalPalette.current
    return SegmentedButtonDefaults.colors(
        activeContainerColor = p.accent, activeContentColor = p.onAccent, activeBorderColor = p.accent,
        inactiveContainerColor = androidx.compose.ui.graphics.Color.Transparent, inactiveContentColor = p.text,
        inactiveBorderColor = p.muted,
    )
}

@Composable
private fun CurrencyPicker(value: Currency, onChange: (Currency) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        Currency.entries.forEachIndexed { i, c ->
            SegmentedButton(
                selected = value == c, onClick = { onChange(c) },
                shape = SegmentedButtonDefaults.itemShape(i, Currency.entries.size),
                icon = {}, colors = segColors(),
            ) { Text("${c.label} (${c.symbol})") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountDialog(
    account: Account?, onDismiss: () -> Unit,
    onSave: (bank: String, number: String, currency: Currency, kind: Account.Kind, rate: Double, start: String?, end: String?, compound: Boolean?, holdings: List<Holding>?) -> Unit,
    /** Cotización de un símbolo (null si Yahoo no lo conoce o no hay red): valida las acciones antes de guardar. */
    checkTicker: (suspend (String) -> io.github.missingus3r.alphasavings.data.StockQuote?)? = null,
) {
    val p = LocalPalette.current
    var bank by remember { mutableStateOf(account?.bank ?: "") }
    var number by remember { mutableStateOf(account?.number ?: "") }
    var currency by remember { mutableStateOf(account?.currency ?: Currency.UYU) }
    var kind by remember { mutableStateOf(account?.kind ?: Account.Kind.SAVINGS) }
    var rateText by remember { mutableStateOf(account?.rate?.takeIf { it > 0 }?.let { Calc.number(it) } ?: "") }
    var start by remember { mutableStateOf(account?.startDate ?: LocalDate.now().toString()) }
    var end by remember { mutableStateOf(account?.endDate ?: LocalDate.now().plusDays(30).toString()) }
    // Las inversiones nuevas arrancan con interés simple; las de antes (sin el dato) eran compuestas.
    var compound by remember { mutableStateOf(account?.takeIf { it.kind == Account.Kind.INVEST }?.let { Calc.isCompound(it) } ?: false) }
    val rate = Calc.parseAmount(rateText)?.takeIf { it >= 0 }
    var holdings by remember { mutableStateOf(account?.holdings.orEmpty().map {
        HoldingDraft(it.name, Calc.number(it.invested), Calc.number(it.value), it.ticker, it.shares?.let { s -> Calc.number(s) } ?: "")
    }) }
    var otherStock by remember { mutableStateOf("") }
    var stockMsg by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val stocks = kind == Account.Kind.STOCKS
    val parsed = holdings.map { h ->
        val inv = Calc.parseAmount(h.invested)?.takeIf { it >= 0 } ?: return@map null
        val ticker = h.ticker?.trim()?.uppercase()?.takeIf { it.isNotEmpty() }
        if (ticker != null) {
            // Con símbolo el valor lo pone el precio en vivo: solo se pide cuántas. Hasta el primer precio vale lo de antes (o lo invertido).
            val shares = Calc.parseAmount(h.shares)?.takeIf { it > 0 } ?: return@map null
            val before = account?.holdings?.firstOrNull { it.ticker == ticker && it.shares == shares }?.value
            Holding(h.name, inv, before ?: inv, ticker, shares)
        } else {
            val v = Calc.parseAmount(h.value)?.takeIf { it >= 0 } ?: return@map null
            Holding(h.name, inv, v)
        }
    }
    val yields = kind == Account.Kind.TERM || kind == Account.Kind.INVEST
    val valid = bank.isNotBlank() && (!yields || rate != null) && (kind != Account.Kind.TERM || end > start) &&
        (!stocks || (holdings.isNotEmpty() && parsed.all { it != null }))
    fun toggleStock(name: String) {
        holdings = if (holdings.any { it.name.equals(name, ignoreCase = true) }) holdings.filterNot { it.name.equals(name, ignoreCase = true) }
        else holdings + HoldingDraft(name, "", "", STOCKS.firstOrNull { it.first == name }?.second)
    }

    TrackModal()

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.modalBorder(),
        containerColor = p.card,
        title = { Text(if (account == null) "Nueva cuenta" else "Editar cuenta") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(bank, { bank = it }, label = { Text("Banco o billetera") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BANKS.forEach { b ->
                        val sel = b == bank
                        Text(b, fontSize = 13.sp, color = if (sel) p.onAccent else p.text,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                .background(if (sel) p.accent else p.muted.copy(alpha = 0.15f))
                                .clickable { bank = b }.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Account.Kind.entries.forEachIndexed { i, k ->
                        SegmentedButton(selected = kind == k, onClick = { kind = k }, icon = {}, colors = segColors(),
                            shape = SegmentedButtonDefaults.itemShape(i, Account.Kind.entries.size)) {
                            // Hasta dos renglones: "Caja de ahorro" no entra en un tercio del ancho (10/12).
                            Text(k.label, fontSize = 12.sp, maxLines = 2, lineHeight = 14.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
                OutlinedTextField(number, { number = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(when (kind) {
                        Account.Kind.SAVINGS -> "Número de caja de ahorro"
                        Account.Kind.STOCKS -> "Cuenta de bolsa o corredor (opcional)"
                        else -> "Número o referencia (opcional)"
                    }) })
                CurrencyPicker(currency) { currency = it }
                if (stocks) {
                    Text("Acciones (tocá para elegir una o varias)", color = p.muted, fontSize = 13.sp)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        (STOCKS.map { it.first } + holdings.map { it.name }.filter { n -> STOCKS.none { it.first.equals(n, ignoreCase = true) } }).forEach { s ->
                            val sel = holdings.any { it.name.equals(s, ignoreCase = true) }
                            Text(s, fontSize = 13.sp, color = if (sel) p.onAccent else p.text,
                                modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.accent else p.muted.copy(alpha = 0.15f))
                                    .clickable { toggleStock(s) }.padding(horizontal = 10.dp, vertical = 6.dp))
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(otherStock, { otherStock = it }, singleLine = true, modifier = Modifier.weight(1f),
                            label = { Text("Otra acción") })
                        TextButton(enabled = otherStock.isNotBlank() && holdings.none { it.name.equals(otherStock.trim(), ignoreCase = true) },
                            onClick = {
                                val n = otherStock.trim()
                                otherStock = ""
                                // Se pregunta a Yahoo si existe (sin importar mayúsculas): si existe, va con precio en vivo; si no, a mano.
                                val t = n.uppercase().takeIf { TICKER.matches(it) }
                                scope.launch {
                                    checking = true
                                    val q = t?.let { checkTicker?.invoke(it) }
                                    checking = false
                                    holdings = holdings + HoldingDraft(if (q != null) t!! else n, "", "", if (q != null) t else null)
                                    stockMsg = if (q != null) "✓ $t" + (q.name?.let { " · $it" } ?: "") + " (cotiza ${Calc.number(q.price)} ${q.currency})"
                                        else "No encontré «$n» en la bolsa: va con «Valor hoy» a mano."
                                }
                            }) { Text(if (checking) "Buscando…" else "Agregar") }
                    }
                    stockMsg?.let { Text(it, color = if (it.startsWith("✓")) p.up else p.muted, fontSize = 12.sp) }
                    holdings.forEachIndexed { i, h ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val live = !h.ticker.isNullOrBlank()
                            Text(h.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = p.text)
                            // El símbolo se puede poner o cambiar acá: con él la acción toma el precio en vivo (una cargada a mano pasa a «en vivo»).
                            OutlinedTextField(h.ticker ?: "", { v -> holdings = holdings.toMutableList().also { it[i] = h.copy(ticker = v.trim().uppercase().ifEmpty { null }) } },
                                singleLine = true, modifier = Modifier.fillMaxWidth(), label = { Text("Símbolo para el precio en vivo (ej. VOO, AAPL)") },
                                placeholder = { Text("Vacío = se carga a mano") })
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (live) {
                                    OutlinedTextField(h.shares, { v -> holdings = holdings.toMutableList().also { it[i] = h.copy(shares = v) } },
                                        singleLine = true, modifier = Modifier.weight(1f), label = { Text("Cantidad") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                                }
                                OutlinedTextField(h.invested, { v -> holdings = holdings.toMutableList().also { it[i] = h.copy(invested = v) } },
                                    singleLine = true, modifier = Modifier.weight(1f), label = { Text("Invertido") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                                if (!live) {
                                    OutlinedTextField(h.value, { v -> holdings = holdings.toMutableList().also { it[i] = h.copy(value = v) } },
                                        singleLine = true, modifier = Modifier.weight(1f), label = { Text("Valor hoy") },
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                                }
                            }
                        }
                    }
                    if (holdings.isEmpty()) Text("Elegí al menos una acción.", color = p.muted, fontSize = 13.sp)
                    else Text("Montos en ${currency.label.lowercase()}. Las que tienen símbolo (AAPL, NVDA…) toman el valor solas con el precio en vivo " +
                        "(el intervalo está en Ajustes). Las que no (Farmashop) llevan «Valor hoy» a mano.", color = p.muted, fontSize = 13.sp)
                }
                if (yields) {
                    OutlinedTextField(rateText, { rateText = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        label = { Text(if (kind == Account.Kind.TERM) "Tasa del banco (% anual)" else "Rendimiento (% anual)") })
                    DateField(if (kind == Account.Kind.TERM) "Fecha de constitución" else "Desde", start, allowPast = true) { start = it }
                    if (kind == Account.Kind.TERM) {
                        DateField("Vencimiento", end, allowPast = true) { end = it }
                        val days = runCatching { java.time.temporal.ChronoUnit.DAYS.between(LocalDate.parse(start), LocalDate.parse(end)) }.getOrDefault(0)
                        Text(if (days > 0) "Plazo: $days días" else "El vencimiento tiene que ser después del inicio",
                            color = if (days > 0) p.muted else p.down, fontSize = 13.sp)
                    }
                    if (kind == Account.Kind.INVEST) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { compound = !compound }) {
                            Checkbox(compound, { compound = it }, colors = CheckboxDefaults.colors(checkedColor = p.accent, checkmarkColor = p.onAccent))
                            Column {
                                Text("Interés compuesto", color = p.text, fontSize = 14.sp)
                                Text("La ganancia se suma al capital cada día y también rinde. Sin marcar: interés simple.", color = p.muted, fontSize = 12.sp)
                            }
                        }
                    }
                    Text("El monto lo cargás después con Ingresar.", color = p.muted, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid && !checking, onClick = {
                scope.launch {
                    // Antes de guardar, cada símbolo tiene que existir en Yahoo (un símbolo mal escrito quedaría «en vivo» sin precio nunca).
                    if (stocks && checkTicker != null) {
                        checking = true
                        val bad = parsed.filterNotNull().mapNotNull { it.ticker }.distinct().filter { checkTicker(it) == null }
                        checking = false
                        if (bad.isNotEmpty()) { stockMsg = "No encontré ${bad.joinToString()} en la bolsa: revisá el símbolo o borralo para cargarla a mano."; return@launch }
                    }
                    onSave(bank.trim(), number.trim(), currency, kind, if (yields) rate ?: 0.0 else 0.0,
                        if (yields) start else null, if (kind == Account.Kind.TERM) end else null,
                        if (kind == Account.Kind.INVEST) compound else null,
                        if (stocks) parsed.filterNotNull() else null)
                }
            }) { Text(if (checking) "Verificando…" else "Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun MoveDialog(
    account: Account, initial: MoveMode, balance: Double, hasEmergency: Boolean,
    onDismiss: () -> Unit, onSave: (Double, Movement.Kind, String, Boolean) -> Unit,
) {
    val p = LocalPalette.current
    var mode by remember { mutableStateOf(initial) }
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var fromEmergency by remember { mutableStateOf(false) }
    val value = Calc.parseAmount(text)?.takeIf { it >= 0 }
    // Lo que se guarda: con signo; al fijar saldo, la diferencia con el saldo de hoy.
    val delta = value?.let {
        when (mode) {
            MoveMode.IN -> it
            MoveMode.OUT -> -it
            MoveMode.SET -> it - balance
        }
    }
    val c = account.currency

    TrackModal()

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.modalBorder(),
        containerColor = p.card,
        title = { Text(account.bank) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    MoveMode.entries.forEachIndexed { i, m ->
                        SegmentedButton(selected = mode == m, onClick = { mode = m },
                            shape = SegmentedButtonDefaults.itemShape(i, MoveMode.entries.size), icon = {}, colors = segColors()) {
                            Text(m.label, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
                Text("Saldo actual: " + Calc.money(balance, c), color = p.muted, fontSize = 14.sp)
                if (mode == MoveMode.SET) Text("Corrige el saldo sin contarlo como ingreso ni retiro.", color = p.muted, fontSize = 13.sp)
                OutlinedTextField(text, { text = it },
                    label = { Text(if (mode == MoveMode.SET) "Saldo correcto (${c.symbol})" else "Monto (${c.symbol})") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("Nota (opcional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                if (mode == MoveMode.OUT && hasEmergency) {
                    Text("¿De dónde sale?", color = p.muted, fontSize = 14.sp)
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        listOf(false to "General", true to "Fondo de emergencia").forEachIndexed { i, (v, label) ->
                            SegmentedButton(selected = fromEmergency == v, onClick = { fromEmergency = v },
                                shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {}, colors = segColors()) {
                                Text(label, fontSize = 13.sp, maxLines = 1)
                            }
                        }
                    }
                    Text(if (fromEmergency) "Baja solo el fondo; las metas quedan igual. Los próximos ingresos lo reponen primero."
                        else "Baja todo en proporción: el fondo y lo que va a las metas.", color = p.muted, fontSize = 13.sp)
                }
                if (delta != null && delta != 0.0) {
                    val after = balance + delta
                    val pct = if (kotlin.math.abs(balance) < 0.005) "" else "  (" + Calc.percent(delta / balance * 100) + ")"
                    if (mode == MoveMode.SET) Text("Corrección de " + Calc.signedMoney(delta, c), color = p.muted, fontWeight = FontWeight.Bold)
                    else Text(Calc.signedMoney(delta, c) + pct, color = if (delta >= 0) p.up else p.down, fontWeight = FontWeight.Bold)
                    Text("Queda en " + Calc.money(after, c), color = p.muted, fontSize = 14.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = delta != null && delta != 0.0, onClick = {
                val kind = when (mode) { MoveMode.IN -> Movement.Kind.IN; MoveMode.OUT -> Movement.Kind.OUT; MoveMode.SET -> Movement.Kind.SET }
                onSave(delta!!, kind, note, mode == MoveMode.OUT && fromEmergency)
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GoalDialog(
    goal: Goal?, accounts: List<Account>, rate: Double,
    goalCount: Int, otherPercent: Double, available: (Currency) -> Double,
    onDismiss: () -> Unit,
    onSave: (String, Double, Currency, String, String?, Int, Double?, String) -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalPalette.current
    var name by remember { mutableStateOf(goal?.name ?: "") }
    var text by remember { mutableStateOf(goal?.target?.let { Calc.number(it) } ?: "") }
    var currency by remember { mutableStateOf(goal?.currency ?: Currency.USD) }
    var deadline by remember { mutableStateOf(goal?.deadline ?: LocalDate.now().plusMonths(6).toString()) }
    var accountId by remember { mutableStateOf(goal?.accountId) }
    var confirmDelete by remember { mutableStateOf(false) }
    val maxPrio = if (goal == null) goalCount + 1 else goalCount
    var prioText by remember { mutableStateOf((goal?.order ?: maxPrio).coerceIn(1, maxPrio).toString()) }
    var pctText by remember { mutableStateOf(goal?.percent?.let { Calc.number(it) } ?: "") }
    var note by remember { mutableStateOf(goal?.note ?: "") }
    val target = Calc.parseAmount(text)?.takeIf { it > 0 }
    val prio = prioText.toIntOrNull()?.takeIf { it in 1..maxPrio }
    val pct = Calc.parseAmount(pctText)?.takeIf { it in 0.0..100.0 }
    val pctOk = pctText.isBlank() || pct != null

    TrackModal()

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.modalBorder(),
        containerColor = p.card,
        title = { Text(if (goal == null) "Nueva meta" else "Editar meta") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Para qué (ej. Viaje, Auto)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(text, { text = it }, label = { Text("Monto objetivo (${currency.symbol})") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                CurrencyPicker(currency) { currency = it }
                if (target != null) {
                    val o = currency.other()
                    Text("= " + Calc.money(Calc.convert(target, currency, o, rate), o) + " al dólar de hoy", color = p.muted, fontSize = 14.sp)
                }
                DateField("Fecha límite", deadline, allowPast = false) { deadline = it }
                OutlinedTextField(prioText, { prioText = it.filter(Char::isDigit) }, singleLine = true,
                    label = { Text("Prioridad (1 a $maxPrio)") }, isError = prio == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(pctText, { pctText = it }, singleLine = true, isError = !pctOk,
                    label = { Text("% de los ahorros para esta meta (opcional)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                if (pct != null) {
                    val total = otherPercent + pct
                    Text("Le tocan " + Calc.money(available(currency) * pct / 100, currency) + " de lo que tenés hoy" +
                        " · entre todas las metas: ${Calc.number(total)} %",
                        color = if (total > 100.005) p.down else p.muted, fontSize = 13.sp)
                } else {
                    Text("Sin porcentaje, la meta cuenta todo lo de la cuenta elegida.", color = p.muted, fontSize = 13.sp)
                }
                if (pct == null) Text("Cuenta con la que ahorrás", color = p.muted, fontSize = 14.sp)
                if (pct == null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf<Account?>(null) + accounts).forEach { a ->
                        val sel = a?.id == accountId
                        Text(a?.bank?.let { "$it (${a.currency.symbol})" } ?: "Todas", fontSize = 13.sp,
                            color = if (sel) p.onAccent else p.text,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                .background(if (sel) p.accent else p.muted.copy(alpha = 0.15f))
                                .clickable { accountId = a?.id }.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
                OutlinedTextField(note, { note = it }, label = { Text("Notas (opcional)") }, minLines = 2, maxLines = 6,
                    modifier = Modifier.fillMaxWidth())
                if (goal != null) {
                    TextButton(onClick = { confirmDelete = true }) { Text("Borrar meta", color = p.down) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && target != null && prio != null && pctOk, onClick = {
                onSave(name.trim(), target!!, currency, deadline, if (pct != null) null else accountId, prio!!, pct, note.trim())
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )

    if (confirmDelete) Confirm("¿Borrar la meta \"$name\"?", onYes = onDelete, onNo = { confirmDelete = false })
}

/** Campo de fecha (ISO adentro, dd/MM/yyyy a la vista) que abre el calendario al tocarlo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(label: String, value: String, allowPast: Boolean, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    var picking by remember { mutableStateOf(false) }
    val shown = runCatching { LocalDate.parse(value).format(DATE) }.getOrDefault(value)
    OutlinedTextField(shown, {}, readOnly = true, enabled = false, label = { Text(label) },
        colors = OutlinedTextFieldDefaults.colors(disabledTextColor = p.text, disabledBorderColor = p.muted, disabledLabelColor = p.muted),
        modifier = Modifier.fillMaxWidth().clickable { picking = true })
    if (picking) {
        val initial = runCatching { LocalDate.parse(value) }.getOrDefault(LocalDate.now())
        val state = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = allowPast ||
                    !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isBefore(LocalDate.now())
            },
        )
        TrackModal()
        DatePickerDialog(
            onDismissRequest = { picking = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { onChange(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                    picking = false
                }) { Text("Listo") }
            },
            dismissButton = { TextButton(onClick = { picking = false }) { Text("Cancelar") } },
        ) { DatePicker(state) }
    }
}

/** Fecha de inicio del ahorro: calendario hasta hoy; «Quitar» la saca. Es la misma que se pone en el escritorio. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SavingsStartDialog(current: String?, today: LocalDate, onDismiss: () -> Unit, onSave: (String?) -> Unit) {
    val initial = current?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: today
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) =
                !Instant.ofEpochMilli(utcTimeMillis).atZone(ZoneOffset.UTC).toLocalDate().isAfter(today)
            override fun isSelectableYear(year: Int) = year <= today.year
        },
    )
    TrackModal()
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                val picked = state.selectedDateMillis?.let { Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString() }
                if (picked != null && picked != current) onSave(picked) else onDismiss()
            }) { Text("Listo") }
        },
        dismissButton = {
            Row {
                if (current != null) TextButton(onClick = { onSave(null) }) { Text("Quitar", color = LocalPalette.current.down) }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        },
    ) { DatePicker(state, title = { Text("Ahorrando desde", modifier = Modifier.padding(start = 24.dp, top = 16.dp)) }) }
}

@Composable
fun Confirm(text: String, onYes: () -> Unit, onNo: () -> Unit) {
    TrackModal()
    AlertDialog(
        onDismissRequest = onNo,
        modifier = Modifier.modalBorder(),
        containerColor = LocalPalette.current.card,
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onYes) { Text("Borrar", color = LocalPalette.current.down) } },
        dismissButton = { TextButton(onClick = onNo) { Text("Cancelar") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailSheet(
    account: Account, movements: List<Movement>, today: LocalDate,
    onDismiss: () -> Unit, onEdit: () -> Unit, onMove: (MoveMode) -> Unit,
    onEditMovement: (Movement) -> Unit,
    onDeleteMovement: (String) -> Unit, onDeleteAccount: () -> Unit,
    splits: Map<String, Calc.Split> = emptyMap(),
    onDecide: (() -> Unit)? = null,
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val c = account.currency
    val history = Calc.history(account.id, movements)
    val closed = Calc.isClosed(account)
    var confirmAccount by remember { mutableStateOf(false) }
    var confirmMove by remember { mutableStateOf<Movement?>(null) }

    TrackModal()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = p.bg) {
        LazyColumn(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(account.bank, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    CurrencyTag(c)
                }
                if (account.number.isNotBlank()) {
                    Text(account.number + "   Copiar", color = p.accentText, fontSize = 14.sp,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { copy(ctx, account.number) }.padding(vertical = 6.dp))
                }
                val y = Calc.yieldOf(account, movements, today)
                Text(secretMoney(y.value, c), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                YieldLines(account, y, onDecide)
                Spacer(Modifier.height(8.dp))
                if (!closed) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("+ Ingresar", p.up, Modifier.weight(1f)) { onMove(MoveMode.IN) }
                    PillButton("− Sacar", p.down, Modifier.weight(1f)) { onMove(MoveMode.OUT) }
                    PillButton("Corregir", p.accent, Modifier.weight(1f)) { onMove(MoveMode.SET) }
                }
                Spacer(Modifier.height(12.dp))
                Text("Movimientos", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(if (closed) "Cuenta cerrada: solo lectura." else "Tocá uno para corregir el monto o la nota.", color = p.muted, fontSize = 13.sp)
                if (history.isEmpty()) Text("Todavía no hay.", color = p.muted)
            }
            items(history, key = { it.movement.id }) { ch ->
                val m = ch.movement
                val fix = m.kind == Movement.Kind.SET
                val tone = if (fix) p.muted else if (m.amount >= 0) p.up else p.down
                // Transferencias y cuentas cerradas: solo lectura (el otro lado quedaría descuadrado).
                val ro = !Calc.canEditMovement(m, account)
                FlatCard(onClick = if (ro) null else ({ onEditMovement(m) })) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(tone))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            val pct = ch.percent?.let { "  " + Calc.percent(it) } ?: ""
                            Text(secretSigned(m.amount, c) + pct, fontWeight = FontWeight.Bold, color = tone)
                            val date = Instant.ofEpochMilli(m.at).atZone(ZoneId.systemDefault()).toLocalDate().format(DATE)
                            val kind = when (m.kind) { Movement.Kind.IN -> "Ingreso"; Movement.Kind.OUT -> "Retiro"; Movement.Kind.SET -> "Corrección" }
                            Text("$date · $kind" + (if (m.fromEmergency) " · del fondo de emergencia" else "") +
                                (if (m.transferId != null) " · transferencia" else "") +
                                (if (m.note.isNotBlank()) " · ${m.note}" else ""), color = p.muted, fontSize = 13.sp)
                            splits[m.id]?.takeIf { it.toFund > 0.5 || it.toGoals > 0.5 }?.let { sp ->
                                Text("→ " + secretMoney(sp.toGoals, Currency.UYU) + " a metas · " + secretMoney(sp.toFund, Currency.UYU) + " al fondo",
                                    color = p.accentText, fontSize = 12.sp)
                            }
                        }
                        if (!ro) IconButton(onClick = { confirmMove = m }) { Icon(Icons.Default.Close, "Borrar", tint = p.muted) }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    if (!closed) TextButton(onClick = onEdit) { Text("Editar cuenta") } else Spacer(Modifier.width(1.dp))
                    TextButton(onClick = { confirmAccount = true }) { Text("Borrar cuenta", color = p.down) }
                }
            }
        }
    }

    if (confirmAccount) Confirm("¿Borrar ${account.bank} y todos sus movimientos?", onYes = onDeleteAccount, onNo = { confirmAccount = false })
    confirmMove?.let { m ->
        Confirm("¿Borrar el movimiento de ${secretSigned(m.amount, c)}?",
            onYes = { onDeleteMovement(m.id); confirmMove = null }, onNo = { confirmMove = null })
    }
}

/**
 * Venció un plazo fijo: extenderlo (el interés pasa al capital, con fechas nuevas) o cerrarlo (la plata
 * va a una cuenta de la misma moneda; si se elige `null`, a una caja nueva del mismo banco).
 */
@Composable
fun ExpiredDialog(
    account: Account, snap: Snapshot, today: LocalDate,
    onDismiss: () -> Unit, onLater: () -> Unit,
    onExtend: (rate: Double, end: String) -> Unit, onClose: (targetId: String?) -> Unit,
) {
    val p = LocalPalette.current
    val c = account.currency
    val plan = remember(account.id) { Calc.extendPlan(account, snap.movements, today) }
    val capital = Calc.balance(account.id, snap.movements)
    val targets = remember(account.id) { Calc.closeTargets(snap, account) }
    var closing by remember { mutableStateOf(false) }
    var rateText by remember { mutableStateOf(Calc.number(account.rate)) }
    var end by remember { mutableStateOf(plan.end.toString()) }
    var target by remember { mutableStateOf(targets.preferred?.id ?: targets.options.firstOrNull()?.id) }
    var pick by remember { mutableStateOf(targets.preferred == null) }
    val rate = Calc.parseAmount(rateText)?.takeIf { it >= 0 }
    val days = runCatching { java.time.temporal.ChronoUnit.DAYS.between(plan.start, LocalDate.parse(end)) }.getOrDefault(0)
    val valid = closing || (rate != null && days > 0)
    fun label(a: Account) = a.bank + " · " + a.kind.label + (if (a.number.isNotBlank()) " ${a.number}" else "")

    TrackModal()

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.modalBorder(),
        containerColor = p.card,
        title = { Text("Venció tu plazo fijo en ${account.bank}") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Capital" to secretMoney(capital, c), "Interés" to secretSigned(plan.interest, c), "Total" to secretMoney(capital + plan.interest, c)).forEach { (k, v) ->
                        // El interés en ámbar, como la etiqueta de la lista: es lo que rindió, no un ingreso.
                        val amber = k == "Interés"
                        val tone = if (amber) Color(0xFFE0A526) else p.muted
                        Column(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).background(tone.copy(alpha = if (amber) 0.18f else 0.12f))
                            .then(if (amber) Modifier.border(1.dp, tone.copy(alpha = 0.7f), RoundedCornerShape(10.dp)) else Modifier).padding(8.dp)) {
                            Text(k, color = p.muted, fontSize = 12.sp)
                            Text(v, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                val venc = account.endDate?.let { runCatching { LocalDate.parse(it).format(DATE) }.getOrNull() } ?: ""
                Text("Venció el $venc. ¿Qué hacemos con la plata?", color = p.muted, fontSize = 13.sp)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(false to "Extender", true to "Cerrar").forEachIndexed { i, (v, l) ->
                        SegmentedButton(selected = closing == v, onClick = { closing = v }, icon = {}, colors = segColors(),
                            shape = SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) }
                    }
                }
                if (!closing) {
                    OutlinedTextField(rateText, { rateText = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), label = { Text("Tasa (% anual)") })
                    Text("Desde el ${plan.start.format(DATE)}", color = p.muted, fontSize = 13.sp)
                    DateField("Nuevo vencimiento", end, allowPast = true) { end = it }
                    Text(if (days > 0) "Plazo: $days días" else "Tiene que ser después del inicio", color = if (days > 0) p.muted else p.down, fontSize = 13.sp)
                    Text("El interés se suma al capital: arranca con ${secretMoney(capital + plan.interest, c)}.", color = p.muted, fontSize = 13.sp)
                } else {
                    val preferred = targets.preferred
                    if (preferred != null && !pick) {
                        Text("Va a ${label(preferred)}", fontWeight = FontWeight.Bold)
                        Text("Elegir otra", color = p.accentText, fontSize = 13.sp, modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { pick = true }.padding(vertical = 4.dp))
                    } else {
                        Text("¿A qué cuenta va la plata? (misma moneda)", color = p.muted, fontSize = 13.sp)
                        (targets.options.map { it.id to label(it) } + (null to "Crear caja de ahorro en ${account.bank.trim()}")).forEach { (id, l) ->
                            val sel = target == id
                            Text(l, color = if (sel) p.onAccent else p.text, fontSize = 14.sp,
                                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                    .background(if (sel) p.accent else p.muted.copy(alpha = 0.12f))
                                    .clickable { target = id }.padding(horizontal = 12.dp, vertical = 10.dp))
                        }
                    }
                    Text("Pasan ${secretMoney(capital + plan.interest, c)} y el plazo queda en «Cerradas», con su historial. No cambia el reparto entre fondo y metas.",
                        color = p.muted, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { if (closing) onClose(target) else onExtend(rate!!, end) }) {
                Text(if (closing) "Cerrar plazo" else "Extender")
            }
        },
        dismissButton = { TextButton(onClick = onLater) { Text("Después") } },
    )
}

/** Los temas como muestras para tocar (Ajustes). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeGrid(current: String, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PALETTES.forEach { t ->
            Column(horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { onPick(t.key) }.padding(6.dp)) {
                Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp)).background(t.bg).padding(10.dp)) {
                    Box(Modifier.fillMaxWidth().height(18.dp).clip(RoundedCornerShape(5.dp)).background(t.accent))
                    Box(Modifier.align(Alignment.BottomStart).width(24.dp).height(10.dp).clip(RoundedCornerShape(3.dp)).background(t.card))
                }
                Text(t.name, fontSize = 13.sp, fontWeight = if (t.key == current) FontWeight.Bold else FontWeight.Normal,
                    color = if (t.key == current) p.accentText else p.text)
            }
        }
    }
}


/** Corrige un movimiento ya cargado: cambia el monto o la nota sin sumar otro movimiento. */
@Composable
fun EditMovementDialog(account: Account, m: Movement, onDismiss: () -> Unit, onSave: (Double, String) -> Unit) {
    val p = LocalPalette.current
    val c = account.currency
    var text by remember { mutableStateOf(Calc.number(kotlin.math.abs(m.amount))) }
    var note by remember { mutableStateOf(m.note) }
    val value = Calc.parseAmount(text)?.takeIf { it >= 0 }
    // Ingreso positivo, retiro negativo; una corrección conserva el signo que tenía.
    val signed = value?.let { if (m.amount < 0) -it else it }
    val label = when (m.kind) { Movement.Kind.IN -> "Ingreso"; Movement.Kind.OUT -> "Retiro"; Movement.Kind.SET -> "Corrección" }
    TrackModal()
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.modalBorder(),
        containerColor = p.card,
        title = { Text("Editar $label".lowercase().replaceFirstChar { it.uppercase() }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Antes: " + Calc.signedMoney(m.amount, c), color = p.muted, fontSize = 14.sp)
                OutlinedTextField(text, { text = it }, label = { Text("Monto (${c.symbol})") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("Nota") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Se corrige este movimiento: no se agrega un ingreso ni un retiro nuevo.", color = p.muted, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(enabled = signed != null && signed != 0.0, onClick = { onSave(signed!!, note) }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Porcentaje del total que se aparta como fondo de emergencia. */
@Composable
fun EmergencyDialog(current: Double, currentFloor: Double, totalUyu: Double, onDismiss: () -> Unit, onSave: (Double, Double) -> Unit) {
    val p = LocalPalette.current
    var text by remember { mutableStateOf(if (current > 0) Calc.number(current) else "") }
    var floorText by remember { mutableStateOf(Calc.number(currentFloor)) }
    val pct = (if (text.isBlank()) 0.0 else Calc.parseAmount(text))?.takeIf { it in 0.0..100.0 }
    val floor = Calc.parseAmount(floorText)?.takeIf { it in 0.0..100.0 }
    TrackModal()
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.modalBorder(),
        containerColor = p.card,
        title = { Text("Fondo de emergencia") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Qué parte de tus ahorros queda apartada para emergencias. Se sincroniza con Mongo.",
                    color = p.muted, fontSize = 14.sp)
                OutlinedTextField(text, { text = it }, label = { Text("Porcentaje (%)") }, singleLine = true, isError = pct == null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
                FlowRow10(listOf(0.0, 10.0, 20.0, 30.0, 50.0)) { text = if (it == 0.0) "" else Calc.number(it) }
                if (pct != null) Text("= " + Calc.money(totalUyu * pct / 100, Currency.UYU), fontWeight = FontWeight.Bold)
                OutlinedTextField(floorText, { floorText = it }, label = { Text("Piso mínimo (% del fondo)") }, singleLine = true,
                    isError = floor == null, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth())
                Text("Cada ingreso cubre primero la cuota del mes de las metas (por prioridad); lo que sobra repone el fondo. " +
                    "Si el fondo queda por debajo del piso, se repone eso antes.", color = p.muted, fontSize = 13.sp)
            }
        },
        confirmButton = { TextButton(enabled = pct != null && floor != null, onClick = { onSave(pct!!, floor!!) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRow10(values: List<Double>, onPick: (Double) -> Unit) {
    val p = LocalPalette.current
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { v ->
            Text("${Calc.number(v)} %", fontSize = 13.sp, color = p.text,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(p.muted.copy(alpha = 0.15f))
                    .clickable { onPick(v) }.padding(horizontal = 10.dp, vertical = 6.dp))
        }
    }
}

/**
 * Lista para reordenar arrastrando desde la manija (≡). `numbered` muestra la posición como
 * prioridad (#1, #2…). Devuelve los ids en el orden nuevo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReorderSheet(title: String, items: List<Pair<String, String>>, numbered: Boolean, onDismiss: () -> Unit, onDone: (List<String>) -> Unit) {
    val p = LocalPalette.current
    val list = remember { androidx.compose.runtime.mutableStateListOf<Pair<String, String>>().apply { addAll(items) } }
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableStateOf(0f) }
    val rowPx = with(androidx.compose.ui.platform.LocalDensity.current) { 64.dp.toPx() }

    TrackModal()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = p.bg, sheetGesturesEnabled = false) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp)) {
            Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Mantené apretada la manija ≡ y arrastrá.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 8.dp))
            list.forEachIndexed { i, (id, label) ->
              // key: la fila arrastrada conserva su identidad (y el gesto) aunque cambie de lugar.
              androidx.compose.runtime.key(id) {
                val isDragged = id == dragging
                Box(
                    Modifier.fillMaxWidth().height(64.dp)
                        .zIndex(if (isDragged) 1f else 0f)
                        .graphicsLayer { translationY = if (isDragged) offset else 0f }
                        .padding(vertical = 4.dp),
                ) {
                    Surface(color = if (isDragged) p.accent else p.card, shape = RoundedCornerShape(12.dp),
                        border = if (p.card == p.bg) androidx.compose.foundation.BorderStroke(1.dp, p.muted.copy(alpha = 0.5f)) else null,
                        modifier = Modifier.fillMaxSize()) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp)) {
                            if (numbered) Text("#${i + 1}", fontWeight = FontWeight.Bold, color = if (isDragged) p.onAccent else p.accentText,
                                modifier = Modifier.width(40.dp))
                            Text(label, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (isDragged) p.onAccent else p.text, modifier = Modifier.weight(1f))
                            Text("≡", fontSize = 26.sp, color = if (isDragged) p.onAccent else p.muted,
                                modifier = Modifier.padding(start = 8.dp)
                                    .pointerInput(id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = { dragging = id; offset = 0f },
                                            onDragEnd = { dragging = null; offset = 0f },
                                            onDragCancel = { dragging = null; offset = 0f },
                                        ) { change, amount ->
                                            change.consume()
                                            offset += amount.y
                                            val from = list.indexOfFirst { it.first == id }
                                            val to = (from + (offset / rowPx).toInt()).coerceIn(0, list.lastIndex)
                                            if (to != from) {
                                                list.add(to, list.removeAt(from))
                                                offset -= (to - from) * rowPx
                                            }
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp))
                        }
                    }
                }
              }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                TextButton(onClick = { onDone(list.map { it.first }) }) { Text("Listo") }
            }
        }
    }
}


/** Un banco en la hoja de ordenar: sus cuentas (id y texto) en el orden elegido. */
private data class ReorderBank(val key: String, val bank: String, val items: List<Pair<String, String>>)

/**
 * Ordenar cuentas ahora que van agrupadas: se ordenan los bancos y, dentro de cada banco con varias
 * cuentas, sus cuentas (sin sacarlas del banco), con flechas. Se guarda banco por banco.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankReorderSheet(accounts: List<Account>, onDismiss: () -> Unit, onDone: (List<String>) -> Unit) {
    val p = LocalPalette.current
    fun label(a: Account) = a.kind.label + " · " + a.currency.symbol + (if (a.number.isNotBlank()) " · ${a.number}" else "")
    var banks by remember {
        mutableStateOf(Calc.groupByBank(accounts).map { g -> ReorderBank(g.key, g.bank.ifBlank { "Sin banco" }, g.accounts.map { it.id to label(it) }) })
    }

    TrackModal()

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = p.bg) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Ordenar cuentas", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Ordená los bancos y, dentro de cada uno, sus cuentas.", color = p.muted, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
            banks.forEachIndexed { i, b ->
                val many = b.items.size > 1
                ReorderRow(
                    text = b.bank, extra = if (many) "${b.items.size} cuentas" else b.items[0].second, bold = true,
                    canUp = i > 0, canDown = i < banks.lastIndex,
                    onUp = { banks = Calc.moveIn(banks, i, i - 1) }, onDown = { banks = Calc.moveIn(banks, i, i + 1) },
                )
                if (many) {
                    Column(Modifier.padding(start = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        b.items.forEachIndexed { j, (_, text) ->
                            fun moveTo(to: Int) { banks = banks.map { if (it.key == b.key) it.copy(items = Calc.moveIn(it.items, j, to)) else it } }
                            ReorderRow(text = text, extra = null, bold = false, canUp = j > 0, canDown = j < b.items.lastIndex,
                                onUp = { moveTo(j - 1) }, onDown = { moveTo(j + 1) })
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Cancelar") }
                TextButton(onClick = { onDone(Calc.flatOrder(banks.map { b -> b.items.map { it.first } })) }) { Text("Listo") }
            }
        }
    }
}

@Composable
private fun ReorderRow(text: String, extra: String?, bold: Boolean, canUp: Boolean, canDown: Boolean, onUp: () -> Unit, onDown: () -> Unit) {
    val p = LocalPalette.current
    Surface(color = p.card, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth(),
        border = if (p.card == p.bg) androidx.compose.foundation.BorderStroke(1.dp, p.muted.copy(alpha = 0.5f)) else null) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 14.dp, end = 4.dp)) {
            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                Text(text, fontSize = 16.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (extra != null) Text(extra, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = onUp, enabled = canUp) { Icon(ChevronUp, "Subir", tint = if (canUp) p.accentText else p.muted.copy(alpha = 0.3f)) }
            IconButton(onClick = onDown, enabled = canDown) { Icon(ChevronDown, "Bajar", tint = if (canDown) p.accentText else p.muted.copy(alpha = 0.3f)) }
        }
    }
}

/** Cuántos diálogos u hojas hay abiertos: con alguno, el fondo de la app se desenfoca. */
object Modal {
    var count by mutableStateOf(0)
}

@Composable
fun TrackModal() {
    androidx.compose.runtime.DisposableEffect(Unit) {
        Modal.count++
        onDispose { Modal.count-- }
    }
}

/** Borde fino de los diálogos (la forma por defecto de Material 3 es de 28 dp). */
@Composable
fun Modifier.modalBorder(): Modifier =
    this.border(1.dp, LocalPalette.current.muted.copy(alpha = 0.55f), RoundedCornerShape(28.dp))
