package io.github.missingus3r.alphasavings.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.launch
import io.github.missingus3r.alphasavings.App
import io.github.missingus3r.alphasavings.data.Account
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Goal
import io.github.missingus3r.alphasavings.data.Snapshot
import io.github.missingus3r.alphasavings.data.SyncState
import io.github.missingus3r.alphasavings.logic.Calc
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

val LocalPalette = staticCompositionLocalOf { PALETTES[1] }

val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
val SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("es-UY"))

/** Qué diálogo u hoja está abierta. */
sealed interface Open {
    data class EditAccount(val account: Account?) : Open
    data class Move(val account: Account, val mode: MoveMode) : Open
    data class EditGoal(val goal: Goal?) : Open
    data class Detail(val accountId: String) : Open
}

enum class Tab(val label: String) { SAVINGS("Ahorros"), MARKETS("Mercados"), SETTINGS("Ajustes") }

enum class MoveMode(val label: String) { IN("Ingresar"), OUT("Sacar"), SET("Fijar saldo") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AhorrosScreen(app: App, p: Palette, onTheme: (String) -> Unit) {
    val snap by app.store.snap.collectAsState()
    val rate by app.rates.rate.collectAsState()
    val sync by app.sync.state.collectAsState()
    var today by remember { mutableStateOf(LocalDate.now()) }
    var open by remember { mutableStateOf<Open?>(null) }
    var tab by remember { mutableStateOf(Tab.SAVINGS) }
    val scope = rememberCoroutineScope()

    // Al volver a la app las cuotas de las metas se recalculan con la fecha de hoy.
    LifecycleResumeEffect(Unit) {
        today = LocalDate.now()
        onPauseOrDispose { }
    }

    MaterialTheme(colorScheme = p.scheme()) {
        CompositionLocalProvider(LocalPalette provides p) {
            Scaffold(
                containerColor = p.bg,
                topBar = {
                    TopAppBar(
                        title = {
                            Column {
                                Text(if (tab == Tab.SAVINGS) "AlphaSavings" else tab.label, fontWeight = FontWeight.Bold)
                                if (tab != Tab.MARKETS) SyncLine(sync)
                            }
                        },
                        actions = {
                            if (tab == Tab.SAVINGS) IconButton(onClick = {
                                scope.launch { app.rates.refresh(force = true) }
                                scope.launch { app.sync.run() }
                            }) { Icon(Icons.Default.Refresh, "Sincronizar") }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = p.bg, scrolledContainerColor = p.bg),
                    )
                },
                bottomBar = {
                    NavigationBar(containerColor = p.card, tonalElevation = 0.dp) {
                        Tab.entries.forEach { t ->
                            NavigationBarItem(
                                selected = tab == t, onClick = { tab = t },
                                icon = { Icon(t.icon(), null) }, label = { Text(t.label) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = p.onAccent, indicatorColor = p.accent, selectedTextColor = p.accentText,
                                    unselectedIconColor = p.muted, unselectedTextColor = p.muted,
                                ),
                            )
                        }
                    }
                },
            ) { pad ->
                when (tab) {
                    Tab.SAVINGS -> Content(snap, rate.uyuPerUsd, rate.at, today, pad) { open = it }
                    Tab.MARKETS -> MarketsScreen(app, rate.uyuPerUsd, pad)
                    Tab.SETTINGS -> SettingsScreen(app, p, pad, onTheme)
                }
            }

            when (val o = open) {
                null -> {}
                is Open.EditAccount -> AccountDialog(o.account, onDismiss = { open = null },
                    onSave = { bank, number, cur, kind, r, start, end ->
                        app.store.saveAccount(o.account?.id, bank, number, cur, kind, r, start, end); open = null
                    })
                is Open.Move -> MoveDialog(o.account, o.mode, Calc.balance(o.account.id, snap.movements),
                    onDismiss = { open = null },
                    onSave = { amount, kind, note -> app.store.addMovement(o.account.id, amount, kind, note); open = null })
                is Open.EditGoal -> GoalDialog(o.goal, snap.accounts.filter { !it.deleted }, rate.uyuPerUsd,
                    onDismiss = { open = null },
                    onSave = { name, target, cur, deadline, acc ->
                        app.store.saveGoal(o.goal?.id, name, target, cur, deadline, acc); open = null
                    },
                    onDelete = { o.goal?.let { app.store.deleteGoal(it.id) }; open = null })
                is Open.Detail -> snap.accounts.find { it.id == o.accountId && !it.deleted }?.let { acc ->
                    DetailSheet(acc, snap.movements, today, onDismiss = { open = null },
                        onEdit = { open = Open.EditAccount(acc) },
                        onMove = { open = Open.Move(acc, it) },
                        onDeleteMovement = { app.store.deleteMovement(it) },
                        onDeleteAccount = { app.store.deleteAccount(acc.id); open = null })
                } ?: run { open = null }
            }
        }
    }
}

@Composable
private fun SyncLine(s: SyncState) {
    val p = LocalPalette.current
    val (color, text) = when (s) {
        SyncState.Idle -> p.muted to "Guardado en el teléfono"
        SyncState.Running -> p.muted to "Sincronizando…"
        is SyncState.Ok -> p.up to "Sincronizado " + hhmm(s.at)
        is SyncState.Failed -> p.down to "Sin conexión: ${s.reason}"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 12.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun hhmm(t: Long) = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(java.util.Date(t))

@Composable
private fun Content(snap: Snapshot, rate: Double, rateAt: Long, today: LocalDate, pad: PaddingValues, open: (Open) -> Unit) {
    val p = LocalPalette.current
    val accounts = snap.accounts.filter { !it.deleted }.sortedBy { it.createdAt }
    val goals = snap.goals.filter { !it.deleted }.sortedBy { it.deadline }
    val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan) = { GridItemSpan(maxLineSpan) }

    // Columnas según el ancho: una en el teléfono, dos o tres en tablet o acostado.
    LazyVerticalGrid(
        columns = GridCells.Adaptive(330.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = full) { TotalCard(snap, rate, rateAt, today) }

        item(span = full) { Header("Metas", "Meta") { open(Open.EditGoal(null)) } }
        if (goals.isEmpty()) item(span = full) { Hint("Poné una meta (por ejemplo US$ 5.000 para diciembre) y te digo cuánto ahorrar por mes.") }
        items(goals, key = { "g" + it.id }) { g ->
            GoalCard(Calc.goal(g, snap, rate, today), accounts.find { it.id == g.accountId }, rate) { open(Open.EditGoal(g)) }
        }

        item(span = full) { Header("Cuentas", "Cuenta") { open(Open.EditAccount(null)) } }
        if (accounts.isEmpty()) item(span = full) { Hint("Agregá tu primera caja de ahorro: banco o billetera, número y moneda.") }
        items(accounts, key = { "a" + it.id }) { a ->
            AccountCard(a, snap, today, onOpen = { open(Open.Detail(a.id)) }, onMove = { open(Open.Move(a, it)) })
        }
    }
}

@Composable
fun FlatCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Surface(
        color = p.card,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
    ) { Box(Modifier.padding(16.dp)) { content() } }
}

@Composable
private fun Header(title: String, add: String, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        TextButton(onClick = onAdd) {
            Icon(Icons.Default.Add, null, Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(add)
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, color = LocalPalette.current.muted, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
private fun TotalCard(snap: Snapshot, rate: Double, rateAt: Long, today: LocalDate) {
    val p = LocalPalette.current
    Surface(color = p.accent, shape = RoundedCornerShape(20.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(20.dp)) {
            Text("Total ahorrado", color = p.onAccent.copy(alpha = 0.8f), fontSize = 14.sp)
            Text(Calc.money(Calc.total(snap, Currency.UYU, rate, today), Currency.UYU), color = p.onAccent,
                fontSize = 32.sp, fontWeight = FontWeight.Bold)
            Text("= " + Calc.money(Calc.total(snap, Currency.USD, rate, today), Currency.USD), color = p.onAccent, fontSize = 18.sp)
            Spacer(Modifier.height(8.dp))
            val when_ = if (rateAt == 0L) "aproximado, sin internet todavía" else "al " + hhmmDate(rateAt)
            Text("Dólar: ${Calc.money(rate, Currency.UYU)} ($when_)", color = p.onAccent.copy(alpha = 0.8f), fontSize = 12.sp)
        }
    }
}

private fun hhmmDate(t: Long) = java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(java.util.Date(t))

@Composable
private fun GoalCard(s: io.github.missingus3r.alphasavings.logic.GoalStatus, account: Account?, rate: Double, onClick: () -> Unit) {
    val p = LocalPalette.current
    val g = s.goal
    val c = g.currency
    val o = c.other()
    fun both(v: Double) = Calc.money(v, c) + "  ·  " + Calc.money(Calc.convert(v, c, o, rate), o)
    val deadline = runCatching { LocalDate.parse(g.deadline).format(DATE) }.getOrDefault(g.deadline)

    FlatCard(onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(g.name, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${(s.progress * 100).toInt()} %", fontWeight = FontWeight.Bold, color = p.accentText)
            }
            Text(both(g.target), fontSize = 14.sp)
            Text("Para el $deadline · ${Calc.timeLeft(s.daysLeft)}" + (account?.let { " · solo ${it.bank}" } ?: ""),
                color = if (s.overdue) p.down else p.muted, fontSize = 13.sp)
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { s.progress.toFloat() },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = p.accent, trackColor = p.muted.copy(alpha = 0.2f), gapSize = 0.dp, drawStopIndicator = {},
            )
            Spacer(Modifier.height(4.dp))
            if (s.reached) {
                Text("¡Meta cumplida! Tenés " + Calc.money(s.saved, c), color = p.up, fontWeight = FontWeight.Bold)
            } else {
                Label("Tenés", both(s.saved))
                Label("Te falta", both(s.remaining))
                Label(if (s.daysLeft < Calc.DAYS_PER_MONTH) "Este mes" else "Por mes", both(s.perMonth), bold = true)
                if (s.daysLeft >= 14) Label("Por semana", both(s.perWeek))
            }
        }
    }
}

@Composable
private fun Label(label: String, value: String, bold: Boolean = false) {
    Row {
        Text(label, color = LocalPalette.current.muted, fontSize = 14.sp, modifier = Modifier.width(88.dp))
        Text(value, fontSize = 14.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    }
}

@Composable
private fun AccountCard(a: Account, snap: Snapshot, today: LocalDate, onOpen: () -> Unit, onMove: (MoveMode) -> Unit) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val y = Calc.yieldOf(a, snap.movements, today)
    val last = Calc.lastChange(a.id, snap.movements)

    FlatCard(onClick = onOpen) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.bank, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (a.kind != Account.Kind.SAVINGS) {
                    Text(if (a.kind == Account.Kind.TERM) "PF" else "INV", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        color = p.onAccent, modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(6.dp))
                            .background(p.accent).padding(horizontal = 8.dp, vertical = 2.dp))
                }
                CurrencyTag(a.currency)
            }
            if (a.number.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { copy(ctx, a.number) }.padding(vertical = 4.dp)) {
                    Text(a.number, color = p.muted, fontSize = 14.sp)
                    Spacer(Modifier.width(8.dp))
                    Text("Copiar", color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(Calc.money(y.value, a.currency), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            YieldLines(a, y)
            if (last != null) {
                val m = last.movement
                val color = if (m.amount >= 0) p.up else p.down
                val pct = last.percent?.let { "  (" + Calc.percent(it) + ")" } ?: ""
                val date = java.time.Instant.ofEpochMilli(m.at).atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(SHORT)
                Text("Último: " + Calc.signedMoney(m.amount, a.currency) + pct + " · " + date, color = color, fontSize = 13.sp)
            } else {
                Text("Sin movimientos", color = p.muted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("+ Ingresar", p.up, Modifier.weight(1f)) { onMove(MoveMode.IN) }
                PillButton("− Sacar", p.down, Modifier.weight(1f)) { onMove(MoveMode.OUT) }
            }
        }
    }
}

/** Debajo del valor: tipo, tasa, interés ganado y vencimiento (plazo fijo) o ganancia (inversión). */
@Composable
fun YieldLines(a: Account, y: io.github.missingus3r.alphasavings.logic.Yield) {
    if (a.kind == Account.Kind.SAVINGS) return
    val p = LocalPalette.current
    val c = a.currency
    val rate = Calc.number(a.rate) + " % anual"
    Text("${a.kind.label} · $rate · capital ${Calc.money(y.capital, c)}", color = p.muted, fontSize = 13.sp)
    if (a.kind == Account.Kind.TERM) {
        val end = a.endDate?.let { runCatching { LocalDate.parse(it).format(DATE) }.getOrNull() } ?: "sin fecha"
        val left = y.daysToEnd?.let { if (it > 0) "en $it ${if (it == 1L) "día" else "días"}" else "vencido" } ?: ""
        Text("Interés ganado ${Calc.signedMoney(y.earned, c)} · al vencer ${Calc.signedMoney(y.atMaturity ?: 0.0, c)}",
            color = p.up, fontSize = 13.sp)
        Text("Vence el $end ($left)", color = if ((y.daysToEnd ?: 1) <= 0) p.accentText else p.muted, fontSize = 13.sp)
    } else {
        Text("Ganancia estimada ${Calc.signedMoney(y.earned, c)}", color = p.up, fontSize = 13.sp)
    }
}

@Composable
fun CurrencyTag(c: Currency) {
    val p = LocalPalette.current
    Text(if (c == Currency.UYU) "UYU" else "USD", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.muted,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(p.muted.copy(alpha = 0.15f)).padding(horizontal = 8.dp, vertical = 2.dp))
}

@Composable
fun PillButton(text: String, color: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(color).clickable(onClick = onClick)
        .padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(text, color = onColor(color), fontWeight = FontWeight.Bold)
    }
}

fun copy(ctx: Context, text: String) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("Número de cuenta", text))
    Toast.makeText(ctx, "Número copiado", Toast.LENGTH_SHORT).show()
}

/** Íconos de las pestañas (los de material-icons-core no traen uno de mercados). */
fun Tab.icon(): androidx.compose.ui.graphics.vector.ImageVector = when (this) {
    Tab.SAVINGS -> Icons.Default.Home
    Tab.SETTINGS -> Icons.Default.Settings
    Tab.MARKETS -> MarketsIcon
}

private val MarketsIcon = androidx.compose.ui.graphics.vector.ImageVector.Builder("Mercados", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        androidx.compose.ui.graphics.vector.PathParser().parsePathString(
            "M16,6l2.29,2.29l-4.88,4.88l-4,-4L2,16.59L3.41,18l6,-6l4,4l6.3,-6.29L22,12V6z"
        ).toNodes(),
        fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black),
    ).build()
