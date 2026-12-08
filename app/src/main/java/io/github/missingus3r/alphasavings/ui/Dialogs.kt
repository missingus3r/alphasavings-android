package io.github.missingus3r.alphasavings.ui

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
import io.github.missingus3r.alphasavings.data.Movement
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
    onSave: (bank: String, number: String, currency: Currency, kind: Account.Kind, rate: Double, start: String?, end: String?) -> Unit,
) {
    val p = LocalPalette.current
    var bank by remember { mutableStateOf(account?.bank ?: "") }
    var number by remember { mutableStateOf(account?.number ?: "") }
    var currency by remember { mutableStateOf(account?.currency ?: Currency.UYU) }
    var kind by remember { mutableStateOf(account?.kind ?: Account.Kind.SAVINGS) }
    var rateText by remember { mutableStateOf(account?.rate?.takeIf { it > 0 }?.let { Calc.number(it) } ?: "") }
    var start by remember { mutableStateOf(account?.startDate ?: LocalDate.now().toString()) }
    var end by remember { mutableStateOf(account?.endDate ?: LocalDate.now().plusDays(30).toString()) }
    val rate = Calc.parseAmount(rateText)?.takeIf { it >= 0 }
    val yields = kind != Account.Kind.SAVINGS
    val valid = bank.isNotBlank() && (!yields || rate != null) && (kind != Account.Kind.TERM || end > start)

    AlertDialog(
        onDismissRequest = onDismiss,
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
                            Text(k.label, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                }
                OutlinedTextField(number, { number = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    label = { Text(if (kind == Account.Kind.SAVINGS) "Número de caja de ahorro" else "Número o referencia (opcional)") })
                CurrencyPicker(currency) { currency = it }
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
                    Text("El monto lo cargás después con Ingresar.", color = p.muted, fontSize = 13.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = {
                onSave(bank.trim(), number.trim(), currency, kind, if (yields) rate ?: 0.0 else 0.0,
                    if (yields) start else null, if (kind == Account.Kind.TERM) end else null)
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
fun MoveDialog(
    account: Account, initial: MoveMode, balance: Double,
    onDismiss: () -> Unit, onSave: (Double, Movement.Kind, String) -> Unit,
) {
    val p = LocalPalette.current
    var mode by remember { mutableStateOf(initial) }
    var text by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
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

    AlertDialog(
        onDismissRequest = onDismiss,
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
                OutlinedTextField(text, { text = it },
                    label = { Text(if (mode == MoveMode.SET) "Saldo nuevo (${c.symbol})" else "Monto (${c.symbol})") },
                    singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth())
                OutlinedTextField(note, { note = it }, label = { Text("Nota (opcional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth())
                if (delta != null && delta != 0.0) {
                    val after = balance + delta
                    val pct = if (kotlin.math.abs(balance) < 0.005) "" else "  (" + Calc.percent(delta / balance * 100) + ")"
                    Text(Calc.signedMoney(delta, c) + pct, color = if (delta >= 0) p.up else p.down, fontWeight = FontWeight.Bold)
                    Text("Queda en " + Calc.money(after, c), color = p.muted, fontSize = 14.sp)
                }
            }
        },
        confirmButton = {
            TextButton(enabled = delta != null && delta != 0.0, onClick = {
                val kind = when (mode) { MoveMode.IN -> Movement.Kind.IN; MoveMode.OUT -> Movement.Kind.OUT; MoveMode.SET -> Movement.Kind.SET }
                onSave(delta!!, kind, note)
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GoalDialog(
    goal: Goal?, accounts: List<Account>, rate: Double,
    onDismiss: () -> Unit,
    onSave: (String, Double, Currency, String, String?) -> Unit,
    onDelete: () -> Unit,
) {
    val p = LocalPalette.current
    var name by remember { mutableStateOf(goal?.name ?: "") }
    var text by remember { mutableStateOf(goal?.target?.let { Calc.number(it) } ?: "") }
    var currency by remember { mutableStateOf(goal?.currency ?: Currency.USD) }
    var deadline by remember { mutableStateOf(goal?.deadline ?: LocalDate.now().plusMonths(6).toString()) }
    var accountId by remember { mutableStateOf(goal?.accountId) }
    var confirmDelete by remember { mutableStateOf(false) }
    val target = Calc.parseAmount(text)?.takeIf { it > 0 }

    AlertDialog(
        onDismissRequest = onDismiss,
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
                Text("Cuenta con la que ahorrás", color = p.muted, fontSize = 14.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    (listOf<Account?>(null) + accounts).forEach { a ->
                        val sel = a?.id == accountId
                        Text(a?.bank?.let { "$it (${a.currency.symbol})" } ?: "Todas", fontSize = 13.sp,
                            color = if (sel) p.onAccent else p.text,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                .background(if (sel) p.accent else p.muted.copy(alpha = 0.15f))
                                .clickable { accountId = a?.id }.padding(horizontal = 10.dp, vertical = 6.dp))
                    }
                }
                if (goal != null) {
                    TextButton(onClick = { confirmDelete = true }) { Text("Borrar meta", color = p.down) }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = name.isNotBlank() && target != null, onClick = {
                onSave(name.trim(), target!!, currency, deadline, accountId)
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

@Composable
fun Confirm(text: String, onYes: () -> Unit, onNo: () -> Unit) {
    AlertDialog(
        onDismissRequest = onNo,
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
    onDeleteMovement: (String) -> Unit, onDeleteAccount: () -> Unit,
) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val c = account.currency
    val history = Calc.history(account.id, movements)
    var confirmAccount by remember { mutableStateOf(false) }
    var confirmMove by remember { mutableStateOf<Movement?>(null) }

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
                Text(Calc.money(y.value, c), fontSize = 30.sp, fontWeight = FontWeight.Bold)
                YieldLines(account, y)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("+ Ingresar", p.up, Modifier.weight(1f)) { onMove(MoveMode.IN) }
                    PillButton("− Sacar", p.down, Modifier.weight(1f)) { onMove(MoveMode.OUT) }
                    PillButton("Fijar saldo", p.accent, Modifier.weight(1f)) { onMove(MoveMode.SET) }
                }
                Spacer(Modifier.height(12.dp))
                Text("Movimientos", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (history.isEmpty()) Text("Todavía no hay.", color = p.muted)
            }
            items(history, key = { it.movement.id }) { ch ->
                val m = ch.movement
                FlatCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(if (m.amount >= 0) p.up else p.down))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            val pct = ch.percent?.let { "  " + Calc.percent(it) } ?: ""
                            Text(Calc.signedMoney(m.amount, c) + pct, fontWeight = FontWeight.Bold,
                                color = if (m.amount >= 0) p.up else p.down)
                            val date = Instant.ofEpochMilli(m.at).atZone(ZoneId.systemDefault()).toLocalDate().format(DATE)
                            val kind = when (m.kind) { Movement.Kind.IN -> "Ingreso"; Movement.Kind.OUT -> "Retiro"; Movement.Kind.SET -> "Ajuste de saldo" }
                            Text("$date · $kind" + (if (m.note.isNotBlank()) " · ${m.note}" else ""), color = p.muted, fontSize = 13.sp)
                        }
                        IconButton(onClick = { confirmMove = m }) { Icon(Icons.Default.Close, "Borrar", tint = p.muted) }
                    }
                }
            }
            item {
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = onEdit) { Text("Editar cuenta") }
                    TextButton(onClick = { confirmAccount = true }) { Text("Borrar cuenta", color = p.down) }
                }
            }
        }
    }

    if (confirmAccount) Confirm("¿Borrar ${account.bank} y todos sus movimientos?", onYes = onDeleteAccount, onNo = { confirmAccount = false })
    confirmMove?.let { m ->
        Confirm("¿Borrar el movimiento de ${Calc.signedMoney(m.amount, c)}?",
            onYes = { onDeleteMovement(m.id); confirmMove = null }, onNo = { confirmMove = null })
    }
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
