package io.github.missingus3r.alphasavings.ui

import androidx.compose.ui.draw.blur
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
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

/** Ojito de Ahorros: con `hidden` los montos propios se muestran como «••••». */
object Privacy {
    var hidden by mutableStateOf(false)
}

/** Montos propios (cuentas, metas, total): respetan el ojito. Mercados y diálogos de carga no. */
fun secretMoney(v: Double, c: Currency): String = if (Privacy.hidden) c.symbol + " ••••" else Calc.money(v, c)
fun secretSigned(v: Double, c: Currency): String = if (Privacy.hidden) (if (v >= 0) "+" else "−") + c.symbol + " ••••" else Calc.signedMoney(v, c)

val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
val SHORT: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.forLanguageTag("es-UY"))

/** Qué diálogo u hoja está abierta. */
sealed interface Open {
    data class EditAccount(val account: Account?) : Open
    data class Move(val account: Account, val mode: MoveMode) : Open
    data class EditGoal(val goal: Goal?) : Open
    data class Detail(val accountId: String) : Open
    data class EditMovement(val accountId: String, val movement: io.github.missingus3r.alphasavings.data.Movement) : Open
    data object Emergency : Open
    data object SavingsStart : Open
    data object ReorderAccounts : Open
    data object ReorderGoals : Open
    data class Expired(val accountId: String) : Open
}

enum class Tab(val label: String) { SAVINGS("Ahorros"), EXPENSES("Gastos"), DOCUMENTS("Documentos"), MARKETS("Mercados"), SETTINGS("Ajustes") }

enum class MoveMode(val label: String) { IN("Ingresar"), OUT("Sacar"), SET("Corregir") }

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
    // El fondo y su piso viajan con los datos (Mongo, colección «ajustes»).
    val emergencyPct = snap.config.emergencyPct
    Calc.floorPct = snap.config.floorPct
    LaunchedEffect(Unit) {
        // Migración de la 0.5.x: el % estaba guardado solo en el teléfono.
        val old = app.prefs.getFloat("emergencyPct", 0f).toDouble()
        if (old > 0 && app.store.snap.value.config.updatedAt == 0L) app.store.saveSettings(old, 50.0)
    }
    var compact by remember { mutableStateOf(app.prefs.getBoolean("compactAccounts", false)) }
    var goalsFolded by remember { mutableStateOf(app.prefs.getBoolean("goalsFolded", false)) }
    var emergencyFolded by remember { mutableStateOf(app.prefs.getBoolean("emergencyFolded", false)) }
    var banksOpen by remember { mutableStateOf(app.prefs.getStringSet("banksOpen", emptySet())!!.toSet()) }
    var closedOpen by remember { mutableStateOf(app.prefs.getBoolean("closedOpen", false)) }
    LaunchedEffect(Unit) { Privacy.hidden = app.prefs.getBoolean("hideAmounts", false) }

    // Acciones con precio en vivo (símbolo + cantidad): se recalculan cada `stocksRefreshSec` (Ajustes) mientras la app
    // está abierta. Solo se escribe si el valor cambió en más de un centavo.
    // Últimos precios (en memoria, no se sincronizan): sirven para la ganancia del día del encabezado.
    var stockQuotes by remember { mutableStateOf<Map<String, io.github.missingus3r.alphasavings.data.StockQuote>>(emptyMap()) }
    // La vuelta arranca de nuevo (y pide precios al toque) cada vez que cambian las acciones en vivo: una nueva no espera el intervalo.
    val stocksKey = snap.accounts.filter { !it.deleted && it.kind == Account.Kind.STOCKS }
        .joinToString("|") { a -> a.id + ":" + a.holdings.filter { it.live }.joinToString(",") { "${it.ticker}x${it.shares}" } }
    LaunchedEffect(stocksKey) {
        while (true) {
            val refreshSec = app.prefs.getInt("stocksRefreshSec", 60)   // se relee en cada vuelta: un cambio en Ajustes vale desde la próxima
            val live = app.store.snap.value.accounts.filter { a ->
                !a.deleted && !Calc.isClosed(a) && a.kind == Account.Kind.STOCKS && a.holdings.any { it.live }
            }
            if (live.isNotEmpty()) {
                val prices = app.markets.stockPrices(live.flatMap { a -> a.holdings.filter { it.live }.mapNotNull { it.ticker } })
                if (prices.isNotEmpty()) stockQuotes = prices
                val usd = app.rates.rate.value.uyuPerUsd
                live.forEach { a ->
                    // Sin cotización del dólar no se puede pasar de una moneda a otra: esas quedan como estaban.
                    val usable = if (usd > 0) prices else prices.filterValues { q -> q.currency.equals(if (a.currency == Currency.UYU) "UYU" else "USD", ignoreCase = true) }
                    Calc.liveHoldings(app.store.snap.value.accounts.first { it.id == a.id }, usable, usd)?.let { app.store.saveHoldings(a.id, it) }
                }
            }
            delay(refreshSec.coerceAtLeast(15) * 1000L)
        }
    }

    // Plazos fijos vencidos: se pregunta al abrir la app; «Después» los saltea hasta que se cierre.
    // rememberSaveable: «Después» sobrevive a girar la pantalla (la actividad se recrea).
    var snoozed by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    fun askNextExpired() {
        // La copia más nueva (la tienda se actualiza al toque, antes que `snap`).
        Calc.expiredTerms(app.store.snap.value, LocalDate.now()).firstOrNull { it.id !in snoozed }?.let { open = Open.Expired(it.id) }
    }
    // Después de la primera sync (bien o mal), para no preguntar por uno que ya se resolvió en la PC. Tope de 10 s.
    LaunchedEffect(Unit) {
        withTimeoutOrNull(10_000) { app.sync.state.first { it is SyncState.Ok || it is SyncState.Failed } }
        delay(300)
        if (open == null) askNextExpired()
    }

    // Al volver a la app las cuotas de las metas se recalculan con la fecha de hoy.
    LifecycleResumeEffect(Unit) {
        today = LocalDate.now()
        onPauseOrDispose { }
    }

    MaterialTheme(colorScheme = p.scheme()) {
        CompositionLocalProvider(LocalPalette provides p) {
            Scaffold(
                // Con un diálogo u hoja abierta el fondo se desenfoca (Android 12 o más nuevo).
                modifier = Modifier.blur(if (Modal.count > 0) 14.dp else 0.dp),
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
                            // El ojito vale para Ahorros, Gastos y Documentos (es uno solo).
                            val own = tab == Tab.SAVINGS || tab == Tab.EXPENSES || tab == Tab.DOCUMENTS
                            if (own) IconButton(onClick = {
                                Privacy.hidden = !Privacy.hidden
                                app.prefs.edit().putBoolean("hideAmounts", Privacy.hidden).apply()
                            }) { Icon(if (Privacy.hidden) EyeOffIcon else EyeIcon, if (Privacy.hidden) "Mostrar montos" else "Ocultar montos") }
                            if (own) IconButton(onClick = {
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
                                icon = { Icon(t.icon(), null) },
                                // Son cinco: con la letra de siempre «Documentos» no entra en un renglón.
                                label = { Text(t.label, fontSize = 11.sp, letterSpacing = 0.sp, maxLines = 1, softWrap = false) },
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
                    Tab.SAVINGS -> Content(snap, rate.uyuPerUsd, rate.at, today, emergencyPct, compact,
                        dayChange = Calc.totalDayChange(snap, stockQuotes, rate.uyuPerUsd, today),
                        onCompact = { compact = !compact; app.prefs.edit().putBoolean("compactAccounts", compact).apply() },
                        goalsFolded = goalsFolded,
                        onFoldGoals = { goalsFolded = !goalsFolded; app.prefs.edit().putBoolean("goalsFolded", goalsFolded).apply() },
                        emergencyFolded = emergencyFolded,
                        onFoldEmergency = { emergencyFolded = !emergencyFolded; app.prefs.edit().putBoolean("emergencyFolded", emergencyFolded).apply() },
                        banksOpen = banksOpen,
                        onToggleBank = { k -> banksOpen = if (k in banksOpen) banksOpen - k else banksOpen + k; app.prefs.edit().putStringSet("banksOpen", banksOpen).apply() },
                        closedOpen = closedOpen,
                        onToggleClosed = { closedOpen = !closedOpen; app.prefs.edit().putBoolean("closedOpen", closedOpen).apply() },
                        pad = pad) { open = it }
                    Tab.EXPENSES -> GastosScreen(app, snap, rate.uyuPerUsd, rate.at, today, pad)
                    Tab.DOCUMENTS -> DocumentosScreen(app, rate.uyuPerUsd, pad)
                    Tab.MARKETS -> MarketsScreen(app, rate, pad)
                    Tab.SETTINGS -> SettingsScreen(app, p, pad, onTheme)
                }
            }

            when (val o = open) {
                null -> {}
                is Open.EditAccount -> AccountDialog(o.account, onDismiss = { open = null },
                    onSave = { bank, number, cur, kind, r, start, end, compound, holdings ->
                        app.store.saveAccount(o.account?.id, bank, number, cur, kind, r, start, end, compound, holdings); open = null
                    },
                    checkTicker = { t -> app.markets.stockPrices(listOf(t))[t] })
                is Open.Move -> MoveDialog(o.account, o.mode, Calc.balance(o.account.id, snap.movements), hasEmergency = emergencyPct > 0,
                    onDismiss = { open = null },
                    onSave = { amount, kind, note, fromEm -> app.store.addMovement(o.account.id, amount, kind, note, fromEm); open = null })
                is Open.EditGoal -> GoalDialog(o.goal, snap.accounts.filter { !it.deleted }, rate.uyuPerUsd,
                    goalCount = snap.goals.count { !it.deleted },
                    otherPercent = Calc.assignedPercent(snap.goals.filter { it.id != o.goal?.id }),
                    available = { cur -> Calc.available(snap, cur, rate.uyuPerUsd, today, emergencyPct) },
                    onDismiss = { open = null },
                    onSave = { name, target, cur, deadline, acc, prio, pct, note ->
                        app.store.saveGoal(o.goal?.id, name, target, cur, deadline, acc, prio, pct, note); open = null
                    },
                    onDelete = { o.goal?.let { app.store.deleteGoal(it.id) }; open = null })
                is Open.Detail -> snap.accounts.find { it.id == o.accountId && !it.deleted }?.let { acc ->
                    DetailSheet(acc, snap.movements, today, onDismiss = { open = null },
                        onEdit = { open = Open.EditAccount(acc) },
                        onMove = { open = Open.Move(acc, it) },
                        onEditMovement = { open = Open.EditMovement(acc.id, it) },
                        onDeleteMovement = { app.store.deleteMovement(it) },
                        splits = if (emergencyPct > 0) Calc.allocate(snap, rate.uyuPerUsd, emergencyPct).splits else emptyMap(),
                        onDecide = if (Calc.expiredTerms(snap, today).any { it.id == acc.id }) ({ open = Open.Expired(acc.id) }) else null,
                        onDeleteAccount = { app.store.deleteAccount(acc.id); open = null })
                } ?: run { open = null }
                is Open.Expired -> snap.accounts.find { it.id == o.accountId && !it.deleted }?.let { acc ->
                    // El vencimiento que se ve al abrir: si al confirmar ya cambió, la tienda no hace nada.
                    val shownEnd = remember(acc.id) { acc.endDate }
                    val ctx = LocalContext.current
                    val stale = { Toast.makeText(ctx, "Este plazo fijo ya se resolvió (quizás desde la PC).", Toast.LENGTH_LONG).show() }
                    ExpiredDialog(acc, snap, today, onDismiss = { open = null },
                        onLater = { snoozed = ArrayList(snoozed + acc.id); open = null; askNextExpired() },
                        onExtend = { r, end -> if (!app.store.extendTerm(acc.id, r, end, shownEnd)) stale(); open = null; askNextExpired() },
                        onClose = { target -> if (!app.store.closeTerm(acc.id, target, shownEnd)) stale(); open = null; askNextExpired() })
                } ?: run { open = null }
                is Open.EditMovement -> snap.accounts.find { it.id == o.accountId }?.let { acc ->
                    EditMovementDialog(acc, o.movement, onDismiss = { open = Open.Detail(acc.id) },
                        onSave = { amount, note -> app.store.editMovement(o.movement.id, amount, note); open = Open.Detail(acc.id) })
                } ?: run { open = null }
                Open.Emergency -> EmergencyDialog(emergencyPct, snap.config.floorPct, Calc.total(snap, Currency.UYU, rate.uyuPerUsd, today),
                    onDismiss = { open = null },
                    onSave = { pct, floor -> app.store.saveSettings(pct, floor); open = null })
                Open.SavingsStart -> SavingsStartDialog(snap.config.savingsStart, today, onDismiss = { open = null },
                    onSave = { app.store.saveSavingsStart(it); open = null })
                Open.ReorderAccounts -> BankReorderSheet(sortedAccounts(snap), onDismiss = { open = null },
                    onDone = { app.store.reorderAccounts(it); open = null })
                Open.ReorderGoals -> ReorderSheet("Prioridad de las metas",
                    sortedGoals(snap).map { it.id to it.name },
                    numbered = true, onDismiss = { open = null },
                    onDone = { app.store.reorderGoals(it); open = null })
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
fun sortedAccounts(snap: Snapshot) = Calc.byOrder(snap.accounts).filter { !Calc.isClosed(it) }

/** Cerradas, la más reciente primero. */
fun closedAccounts(snap: Snapshot) = Calc.byOrder(snap.accounts).filter { Calc.isClosed(it) }.sortedByDescending { it.closedAt ?: 0L }

fun sortedGoals(snap: Snapshot) =
    snap.goals.filter { !it.deleted }.sortedWith(compareBy({ it.order ?: Int.MAX_VALUE }, { it.deadline }))

@Composable
private fun Content(
    snap: Snapshot, rate: Double, rateAt: Long, today: LocalDate, emergencyPct: Double,
    compact: Boolean, dayChange: Calc.DayChange?, onCompact: () -> Unit,
    goalsFolded: Boolean, onFoldGoals: () -> Unit, emergencyFolded: Boolean, onFoldEmergency: () -> Unit,
    banksOpen: Set<String>, onToggleBank: (String) -> Unit, closedOpen: Boolean, onToggleClosed: () -> Unit,
    pad: PaddingValues, open: (Open) -> Unit,
) {
    val p = LocalPalette.current
    val accounts = sortedAccounts(snap)
    val groups = Calc.groupByBank(accounts)
    val closed = closedAccounts(snap)
    val expired = Calc.expiredTerms(snap, today).map { it.id }.toSet()
    val decide: (Account) -> (() -> Unit)? = { a -> if (a.id in expired) ({ open(Open.Expired(a.id)) }) else null }
    val goals = sortedGoals(snap)
    val assigned = Calc.assignedPercent(goals)
    val full: (androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope.() -> GridItemSpan) = { GridItemSpan(maxLineSpan) }

    // Columnas según el ancho: una en el teléfono, dos o tres en tablet o acostado.
    LazyVerticalGrid(
        columns = GridCells.Adaptive(330.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = full) { TotalCard(snap, rate, rateAt, today, dayChange) { open(Open.SavingsStart) } }
        item(span = full) { EmergencyCard(snap, rate, today, emergencyPct, emergencyFolded, onFoldEmergency) { open(Open.Emergency) } }

        item(span = full) {
            Header("Metas", "Meta", onSort = if (goals.size > 1) ({ open(Open.ReorderGoals) }) else null,
                fold = if (goals.isNotEmpty()) goalsFolded to onFoldGoals else null) { open(Open.EditGoal(null)) }
        }
        if (goals.isEmpty()) item(span = full) { Hint("Poné una meta (por ejemplo US$ 5.000 para diciembre) y te digo cuánto ahorrar por mes.") }
        if (assigned > 100.005) item(span = full) {
            Text("Ojo: las metas tienen asignado el ${Calc.number(assigned)} % de los ahorros (más de 100 %).",
                color = p.down, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
        }
        if (goalsFolded) {
            // Plegadas: una línea por meta con su avance; se toca para editarla.
            item(span = full) {
                FlatCard {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        goals.forEachIndexed { i, g ->
                            val st = Calc.goal(g, snap, rate, today, emergencyPct)
                            Column(Modifier.clip(RoundedCornerShape(8.dp)).clickable { open(Open.EditGoal(g)) }) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("#${i + 1}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.accentText, modifier = Modifier.width(32.dp))
                                    Text(g.name, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("${(st.progress * 100).toInt()} %", fontWeight = FontWeight.Bold, color = p.accentText)
                                }
                                Spacer(Modifier.height(4.dp))
                                LinearProgressIndicator(progress = { st.progress.toFloat() },
                                    modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)),
                                    color = p.accent, trackColor = p.muted.copy(alpha = 0.2f), gapSize = 0.dp, drawStopIndicator = {})
                            }
                        }
                    }
                }
            }
        } else items(goals, key = { "g" + it.id }) { g ->
            GoalCard(Calc.goal(g, snap, rate, today, emergencyPct), accounts.find { it.id == g.accountId }, rate,
                priority = goals.indexOf(g) + 1) { open(Open.EditGoal(g)) }
        }

        item(span = full) {
            Header("Cuentas", "Cuenta", onSort = if (accounts.size > 1) ({ open(Open.ReorderAccounts) }) else null,
                extra = if (accounts.isNotEmpty()) (if (compact) "Expandir" else "Compacto") to onCompact else null) { open(Open.EditAccount(null)) }
        }
        if (accounts.isEmpty()) item(span = full) { Hint("Agregá tu primera caja de ahorro: banco o billetera, número y moneda.") }
        else item(span = full, key = "legend") { KindLegend(accounts) }
        if (compact) {
            // Compacto: dos por fila, solo banco y saldo; se toca para ver el detalle. Cada banco va en
            // su tarjeta, que se abre, aunque tenga una sola cuenta (pedido del dueño, 10/12).
            item(span = full) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    groups.forEach { g ->
                        BankCard(g, snap, today, g.key in banksOpen, g.accounts.any { it.id in expired }) { onToggleBank(g.key) }
                        if (g.key in banksOpen) Nested { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { MiniRows(g.accounts, snap, today, open) } }
                    }
                }
            }
        } else groups.forEach { g ->
            item(span = full, key = "b" + g.key) {
                BankCard(g, snap, today, g.key in banksOpen, g.accounts.any { it.id in expired }) { onToggleBank(g.key) }
            }
            if (g.key in banksOpen) items(g.accounts, key = { "a" + it.id }) { a ->
                Nested { AccountCard(a, snap, today, onOpen = { open(Open.Detail(a.id)) }, onMove = { open(Open.Move(a, it)) }, onDecide = decide(a), onEdit = { open(Open.EditAccount(a)) }) }
            }
        }

        if (closed.isNotEmpty()) {
            item(span = full, key = "closed") {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable(onClick = onToggleClosed).padding(vertical = 6.dp)) {
                    Icon(if (closedOpen) ChevronUp else ChevronDown, null, tint = p.muted)
                    Spacer(Modifier.width(6.dp))
                    Text("Cerradas (${closed.size})", color = p.muted, fontSize = 15.sp)
                }
            }
            if (closedOpen) items(closed, key = { "c" + it.id }, span = { GridItemSpan(maxLineSpan) }) { a ->
                FlatCard(onClick = { open(Open.Detail(a.id)) }) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(a.bank, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(8.dp))
                        CurrencyTag(a.currency, small = true)
                        Spacer(Modifier.width(8.dp))
                        Text(a.kind.label, color = p.muted, fontSize = 13.sp)
                        Spacer(Modifier.weight(1f))
                        Text("Cerrada el " + closedDate(a), color = p.muted, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

/** Las cuentas de un banco abierto: corridas a la derecha, con una raya del color de acento a la izquierda. */
@Composable
private fun Nested(content: @Composable () -> Unit) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
        Spacer(Modifier.width(6.dp))
        Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(p.accent.copy(alpha = 0.5f)))
        Spacer(Modifier.width(9.dp))
        Box(Modifier.weight(1f)) { content() }
    }
}

/** Cuentas compactas de a dos por fila. */
@Composable
private fun MiniRows(list: List<Account>, snap: Snapshot, today: LocalDate, open: (Open) -> Unit) {
    list.chunked(2).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { a -> MiniAccountCard(a, snap, today, Modifier.weight(1f)) { open(Open.Detail(a.id)) } }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
}

private fun closedDate(a: Account): String =
    a.closedAt?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(DATE) } ?: ""

/** Encabezado de un banco (con una o varias cuentas): nombre, cuántas, saldo por moneda y aviso si algo venció. Se toca para abrir. */
@Composable
private fun BankCard(g: io.github.missingus3r.alphasavings.logic.BankGroup, snap: Snapshot, today: LocalDate, isOpen: Boolean, hasExpired: Boolean, onToggle: () -> Unit) {
    val p = LocalPalette.current
    val totals = listOf(Currency.UYU, Currency.USD).filter { cur -> g.accounts.any { it.currency == cur } }
        .joinToString(" · ") { cur -> secretMoney(g.accounts.filter { it.currency == cur }.sumOf { Calc.value(it, snap.movements, today) }, cur) }
    FlatCard(onClick = onToggle) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(if (isOpen) ChevronUp else ChevronDown, if (isOpen) "Cerrar" else "Abrir", tint = p.accentText)
                Spacer(Modifier.width(6.dp))
                Text(g.bank.ifBlank { "Sin banco" }, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Text(if (g.accounts.size == 1) "1 cuenta" else "${g.accounts.size} cuentas", color = p.muted, fontSize = 13.sp)
                if (hasExpired) {
                    Spacer(Modifier.width(8.dp))
                    Text("Vencido", fontSize = 12.sp, color = p.text, modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(p.down.copy(alpha = 0.2f)).border(1.dp, p.down.copy(alpha = 0.6f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 1.dp))
                }
            }
            Text(totals, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 30.dp, top = 2.dp))
        }
    }
}

@Composable
fun FlatCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, kind: Account.Kind? = null, content: @Composable () -> Unit) {
    val p = LocalPalette.current
    // Con `kind`, la tarjeta toma el color del tipo de cuenta: un tinte de fondo y una raya a la izquierda.
    val kc = kind?.let { kindColor(it) }
    Surface(
        color = if (kc != null) lerp(p.card, kc, 0.16f) else p.card,
        shape = RoundedCornerShape(16.dp),
        // En el tema de negro total las tarjetas son del color del fondo: se marcan con un borde.
        border = if (p.card == p.bg) androidx.compose.foundation.BorderStroke(1.dp, p.muted.copy(alpha = 0.5f)) else null,
        modifier = modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it },
    ) {
        Box(Modifier.drawBehind { if (kc != null) drawRect(kc, size = Size(4.dp.toPx(), size.height)) }.padding(16.dp)) { content() }
    }
}

/** Azul = caja de ahorro, violeta = plazo fijo, rosa = inversión, turquesa = acciones (verde, rojo y ámbar ya son ingreso, retiro y ganancia). */
fun kindColor(k: Account.Kind): Color = when (k) {
    Account.Kind.SAVINGS -> Color(0xFF3B82F6)
    Account.Kind.TERM -> Color(0xFFA855F7)
    Account.Kind.INVEST -> Color(0xFFEC4899)
    Account.Kind.STOCKS -> Color(0xFF14B8A6)
}

/** Qué color es cada tipo de cuenta (solo los tipos que hay, si son más de uno). */
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun KindLegend(accounts: List<Account>) {
    val p = LocalPalette.current
    val kinds = Account.Kind.entries.filter { k -> accounts.any { it.kind == k } }
    if (kinds.size < 2) return
    // FlowRow: con los cuatro tipos no entran en una línea y «Acciones» se partía en sílabas (10/12).
    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(horizontal = 4.dp)) {
        kinds.forEach { k ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).clip(RoundedCornerShape(3.dp)).background(kindColor(k).copy(alpha = 0.45f)))
                Spacer(Modifier.width(6.dp))
                Text(k.label, color = p.muted, fontSize = 13.sp, maxLines = 1, softWrap = false)
            }
        }
    }
}

@Composable
private fun Header(
    title: String, add: String, onSort: (() -> Unit)? = null, extra: Pair<String, () -> Unit>? = null,
    fold: Pair<Boolean, () -> Unit>? = null, onAdd: () -> Unit,
) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        fold?.let { (folded, f) ->
            IconButton(onClick = f) { Icon(if (folded) ChevronDown else ChevronUp, if (folded) "Desplegar" else "Plegar", tint = p.accentText) }
        }
        extra?.let { (label, f) ->
            IconButton(onClick = f) { Icon(if (label == "Compacto") GridIcon else ListIcon, label, tint = p.accentText) }
        }
        if (onSort != null) IconButton(onClick = onSort) { Icon(SortIcon, "Ordenar", tint = p.accentText) }
        IconButton(onClick = onAdd) { Icon(Icons.Default.Add, "Agregar ${add.lowercase()}", tint = p.accentText) }
    }
}

val ChevronUp = svgIcon("Plegar", "M7.41,15.41L12,10.83l4.59,4.58L18,14l-6,-6 -6,6z")
val ChevronDown = svgIcon("Desplegar", "M7.41,8.59L12,13.17l4.59,-4.58L18,10l-6,6 -6,-6 1.41,-1.41z")

private val SortIcon = svgIcon("Ordenar", "M16,17.01V10h-2v7.01h-3L15,21l4,-3.99h-3zM9,3L5,6.99h3V14h2V6.99h3L9,3z")
private val GridIcon = svgIcon("Compacto", "M3,3v8h8V3H3zM9,9H5V5h4V9zM3,13v8h8v-8H3zM9,19H5v-4h4V19zM13,3v8h8V3H13zM19,9h-4V5h4V9zM13,13v8h8v-8H13zM19,19h-4v-4h4V19z")
private val ListIcon = svgIcon("Expandir", "M3,13h2v-2H3v2zM3,17h2v-2H3v2zM3,9h2V7H3v2zM7,13h14v-2H7v2zM7,17h14v-2H7v2zM7,7v2h14V7H7z")

@Composable
private fun TotalCard(snap: Snapshot, rate: Double, rateAt: Long, today: LocalDate, dayChange: Calc.DayChange? = null, onStart: () -> Unit) {
    val p = LocalPalette.current
    val on = p.onAccent
    val live = snap.accounts.filter { !it.deleted }
    val inUyu = live.filter { it.currency == Currency.UYU }.sumOf { Calc.value(it, snap.movements, today) }
    val inUsd = live.filter { it.currency == Currency.USD }.sumOf { Calc.value(it, snap.movements, today) }
    val totalUyu = Calc.total(snap, Currency.UYU, rate, today)
    val big = secretMoney(totalUyu, Currency.UYU)
    // El número grande ocupa el ancho: cuanto más largo, un poco más chico, siempre en una línea.
    val bigSize = when { big.length <= 10 -> 46.sp; big.length <= 13 -> 40.sp; else -> 34.sp }
    val shade = androidx.compose.ui.graphics.lerp(p.accent, if (on == Color.White) Color.Black else Color.White, 0.18f)

    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(androidx.compose.ui.graphics.Brush.linearGradient(listOf(p.accent, shade)))
            .padding(horizontal = 22.dp, vertical = 22.dp),
    ) {
        Column {
            Text("TOTAL AHORRADO", color = on.copy(alpha = 0.75f), fontSize = 12.sp, fontWeight = FontWeight.Bold,
                letterSpacing = 1.5.sp)
            Spacer(Modifier.height(4.dp))
            Text(big, color = on, fontSize = bigSize, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                letterSpacing = (-0.5).sp, lineHeight = bigSize)
            Text("≈ " + secretMoney(Calc.total(snap, Currency.USD, rate, today), Currency.USD), color = on,
                fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            if (dayChange != null) {
                // Cuánto cambió el total desde ayer (ingresos, intereses y acciones en vivo): verde si sube, rojo si baja.
                val c = if (dayChange.uyu >= 0) p.up else p.down
                Text("Hoy vs. ayer: " + secretSigned(dayChange.uyu, Currency.UYU) + " (" + Calc.percent(dayChange.pct) + ")",
                    color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 8.dp).clip(RoundedCornerShape(50)).background(c)
                        .padding(horizontal = 12.dp, vertical = 4.dp))
            }
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatPill("En pesos", secretMoney(inUyu, Currency.UYU), on, Modifier.weight(1f))
                StatPill("En dólares", secretMoney(inUsd, Currency.USD), on, Modifier.weight(1f))
            }
            // Con fecha de inicio (Ajustes del escritorio o tocando la línea de abajo): promedio por mes.
            val start = snap.config.savingsStart
            Calc.monthlyAverage(totalUyu, start, today)?.let { avg ->
                Spacer(Modifier.height(8.dp))
                StatPill("Promedio por mes", secretMoney(avg, Currency.UYU), on, Modifier.fillMaxWidth())
            }
            Spacer(Modifier.height(10.dp))
            val when_ = if (rateAt == 0L) "aproximado" else hhmmDate(rateAt)
            Text("Dólar ${Calc.money(rate, Currency.UYU)} · $when_", color = on.copy(alpha = 0.7f), fontSize = 12.sp)
            // Desde cuándo se ahorra; se toca para cambiarla.
            val since = start?.let { runCatching { LocalDate.parse(it).format(DATE) }.getOrNull() }
            Text(if (since != null) "Ahorrando desde el $since, ${Calc.agoLabel(start, today)}" else "¿Desde cuándo ahorrás? Tocá para ponerlo",
                color = on.copy(alpha = 0.85f), fontSize = 13.sp, textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline,
                modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(6.dp)).clickable(onClick = onStart).padding(vertical = 4.dp))
        }
    }
}

@Composable
private fun StatPill(label: String, value: String, on: Color, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(on.copy(alpha = 0.12f)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(label, color = on.copy(alpha = 0.75f), fontSize = 12.sp)
        Text(value, color = on, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
    }
}

/** Fondo de emergencia: el porcentaje apartado de los ahorros y cuánto es. Se toca para cambiarlo. */
@Composable
private fun EmergencyCard(snap: Snapshot, rate: Double, today: LocalDate, pct: Double, folded: Boolean, onFold: () -> Unit, onEdit: () -> Unit) {
    val p = LocalPalette.current
    FlatCard(onClick = onEdit) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Fondo de emergencia", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f))
                if (folded && pct > 0.0) Text(secretMoney(Calc.emergency(snap, Currency.UYU, rate, today, pct), Currency.UYU) + "  ·  ",
                    color = p.muted, fontSize = 14.sp)
                Text("${Calc.number(pct)} %", fontWeight = FontWeight.Bold, color = p.accentText)
                Icon(if (folded) ChevronDown else ChevronUp, if (folded) "Desplegar" else "Plegar", tint = p.accentText,
                    modifier = Modifier.padding(start = 6.dp).clip(CircleShape).clickable(onClick = onFold).padding(4.dp))
            }
            if (folded) {
                // Plegado: solo la línea de arriba.
            } else if (pct <= 0.0) {
                Text("Tocá para apartar un porcentaje de tus ahorros como fondo de emergencia.", color = p.muted, fontSize = 14.sp)
            } else {
                Text(secretMoney(Calc.emergency(snap, Currency.UYU, rate, today, pct), Currency.UYU) + "  ·  " +
                    secretMoney(Calc.emergency(snap, Currency.USD, rate, today, pct), Currency.USD), fontSize = 16.sp)
                Text("Para metas quedan " + secretMoney(Calc.available(snap, Currency.UYU, rate, today, pct), Currency.UYU),
                    color = p.muted, fontSize = 13.sp)
                val missing = Calc.emergencyMissing(snap, Currency.UYU, rate, today, pct)
                if (missing > 0.5) Text("Faltan " + secretMoney(missing, Currency.UYU) +
                    " para completarlo: se repone con lo que sobre después de la cuota de las metas",
                    color = p.down, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun hhmmDate(t: Long) = java.text.SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(java.util.Date(t))

@Composable
private fun GoalCard(s: io.github.missingus3r.alphasavings.logic.GoalStatus, account: Account?, rate: Double, priority: Int, onClick: () -> Unit) {
    val p = LocalPalette.current
    val g = s.goal
    val c = g.currency
    val o = c.other()
    fun both(v: Double) = secretMoney(v, c) + "  ·  " + secretMoney(Calc.convert(v, c, o, rate), o)
    val deadline = runCatching { LocalDate.parse(g.deadline).format(DATE) }.getOrDefault(g.deadline)

    FlatCard(onClick = onClick) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("#$priority", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = p.onAccent,
                    modifier = Modifier.padding(end = 8.dp).clip(RoundedCornerShape(6.dp)).background(p.accent)
                        .padding(horizontal = 7.dp, vertical = 2.dp))
                Text(g.name, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("${(s.progress * 100).toInt()} %", fontWeight = FontWeight.Bold, color = p.accentText)
            }
            Text(both(g.target), fontSize = 14.sp)
            g.percent?.let { Text("Recibe el ${Calc.number(it)} % de los ahorros", color = p.accentText, fontSize = 13.sp) }
            if (s.filling) Text("⏳ Se está llenando ahora (reparto secuencial)", color = p.accentText, fontSize = 13.sp)
            Text("Para el $deadline · ${Calc.timeLeft(s.daysLeft)}" + (account?.let { " · solo ${it.bank}" } ?: ""),
                color = if (s.overdue) p.down else p.muted, fontSize = 13.sp)
            if (g.note.isNotBlank()) Text(g.note, color = p.muted, fontSize = 13.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic,
                maxLines = 4, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { s.progress.toFloat() },
                modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                color = p.accent, trackColor = p.muted.copy(alpha = 0.2f), gapSize = 0.dp, drawStopIndicator = {},
            )
            Spacer(Modifier.height(4.dp))
            if (s.reached) {
                Text("¡Meta cumplida! Tenés " + secretMoney(s.saved, c), color = p.up, fontWeight = FontWeight.Bold)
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
private fun MiniAccountCard(a: Account, snap: Snapshot, today: LocalDate, modifier: Modifier, onOpen: () -> Unit) {
    val p = LocalPalette.current
    FlatCard(modifier = modifier, onClick = onOpen, kind = a.kind) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.bank, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f))
                CurrencyTag(a.currency, small = true)
            }
            Text(secretMoney(Calc.value(a, snap.movements, today), a.currency), fontSize = 18.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (a.kind != Account.Kind.SAVINGS) Text(a.kind.label, color = p.muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun AccountCard(a: Account, snap: Snapshot, today: LocalDate, onOpen: () -> Unit, onMove: (MoveMode) -> Unit, onDecide: (() -> Unit)? = null, onEdit: () -> Unit = {}) {
    val p = LocalPalette.current
    val ctx = LocalContext.current
    val y = Calc.yieldOf(a, snap.movements, today)
    val last = Calc.lastChange(a.id, snap.movements)

    FlatCard(onClick = onOpen, kind = a.kind) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(a.bank, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.weight(1f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (a.kind != Account.Kind.SAVINGS) {
                    Text(when (a.kind) { Account.Kind.TERM -> "PF"; Account.Kind.STOCKS -> "ACC"; else -> "INV" }, fontSize = 12.sp, fontWeight = FontWeight.Bold,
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
            Text(secretMoney(y.value, a.currency), fontSize = 26.sp, fontWeight = FontWeight.Bold)
            YieldLines(a, y, onDecide)
            if (a.kind == Account.Kind.STOCKS) {
                a.holdings.forEach { h ->
                    val gain = h.value - h.invested
                    Text(h.name + (if (h.live) " · " + Calc.number(h.shares!!) + " acc. · en vivo" else "") + " · " +
                        secretMoney(h.value, a.currency) + " (" + secretSigned(gain, a.currency) +
                        (if (h.invested > 0) ", " + Calc.percent(gain / h.invested * 100) else "") + ")",
                        color = if (gain >= 0) p.up else p.down, fontSize = 13.sp)
                }
            } else if (last != null) {
                val m = last.movement
                val color = if (m.amount >= 0) p.up else p.down
                val pct = last.percent?.let { "  (" + Calc.percent(it) + ")" } ?: ""
                val date = java.time.Instant.ofEpochMilli(m.at).atZone(java.time.ZoneId.systemDefault()).toLocalDate().format(SHORT)
                Text("Último: " + secretSigned(m.amount, a.currency) + pct + " · " + date, color = color, fontSize = 13.sp)
            } else {
                Text("Sin movimientos", color = p.muted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(10.dp))
            // Las acciones no tienen Ingresar/Sacar: su valor se actualiza solo con el precio en vivo (y se editan desde el detalle).
            if (a.kind != Account.Kind.STOCKS) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("+ Ingresar", p.up, Modifier.weight(1f)) { onMove(MoveMode.IN) }
                PillButton("− Sacar", p.down, Modifier.weight(1f)) { onMove(MoveMode.OUT) }
            }
        }
    }
}

/** Debajo del valor: tipo, tasa, interés ganado y vencimiento (plazo fijo) o ganancia (inversión). */
@Composable
fun YieldLines(a: Account, y: io.github.missingus3r.alphasavings.logic.Yield, onDecide: (() -> Unit)? = null) {
    val p = LocalPalette.current
    if (Calc.isClosed(a)) {
        Text("${a.kind.label} cerrado el ${closedDate(a)}", color = p.muted, fontSize = 13.sp)
        return
    }
    if (a.kind == Account.Kind.SAVINGS) return
    val c = a.currency
    if (a.kind == Account.Kind.STOCKS) {
        Text("Acciones · invertido ${secretMoney(y.capital, c)}", color = p.muted, fontSize = 13.sp)
        AmberTag("Ganancia ", secretSigned(y.earned, c), if (y.capital > 0) " · " else "", if (y.capital > 0) Calc.percent(y.earned / y.capital * 100) else "")
        return
    }
    val rate = Calc.number(a.rate) + " % anual" +
        (if (a.kind == Account.Kind.INVEST) (if (Calc.isCompound(a)) " · compuesto" else " · simple") else "")
    Text("${a.kind.label} · $rate · capital ${secretMoney(y.capital, c)}", color = p.muted, fontSize = 13.sp)
    if (a.kind == Account.Kind.TERM) {
        val end = a.endDate?.let { runCatching { LocalDate.parse(it).format(DATE) }.getOrNull() } ?: "sin fecha"
        val left = y.daysToEnd?.let { if (it > 0) "en $it ${if (it == 1L) "día" else "días"}" else "vencido" } ?: ""
        AmberTag("Interés ganado ", secretSigned(y.earned, c), " · al vencer ", secretSigned(y.atMaturity ?: 0.0, c))
        if (onDecide != null) {
            Text("Vencido el $end: decidir", fontSize = 12.sp, color = p.text, modifier = Modifier.padding(top = 4.dp).clip(RoundedCornerShape(50))
                .background(p.down.copy(alpha = 0.2f)).border(1.dp, p.down.copy(alpha = 0.6f), RoundedCornerShape(50))
                .clickable(onClick = onDecide).padding(horizontal = 10.dp, vertical = 3.dp))
        } else {
            Text("Vence el $end ($left)", color = if ((y.daysToEnd ?: 1) <= 0) p.accentText else p.muted, fontSize = 13.sp)
        }
    } else {
        AmberTag("Ganancia estimada ", secretSigned(y.earned, c))
    }
}

/**
 * Etiqueta ámbar para lo que rindió (ganancia estimada, interés ganado), para no confundirlo con los
 * ingresos en verde. `parts` alterna texto normal y montos en negrita.
 */
@Composable
fun AmberTag(vararg parts: String) {
    val p = LocalPalette.current
    val amber = Color(0xFFE0A526)
    val shape = RoundedCornerShape(50)
    Row(Modifier.padding(top = 2.dp).clip(shape).background(amber.copy(alpha = 0.18f)).border(1.dp, amber.copy(alpha = 0.7f), shape)
        .padding(horizontal = 9.dp, vertical = 2.dp)) {
        parts.forEachIndexed { i, t -> Text(t, color = p.text, fontSize = 12.sp, fontWeight = if (i % 2 == 1) FontWeight.Bold else FontWeight.Normal) }
    }
}

@Composable
fun CurrencyTag(c: Currency, small: Boolean = false) {
    // Pesos en azul, dólares en verde (los mismos en todos los temas).
    val bg = currencyColor(c)
    Text(if (c == Currency.UYU) "UYU" else "USD", fontSize = if (small) 11.sp else 12.sp, fontWeight = FontWeight.Bold, color = onColor(bg),
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = if (small) 6.dp else 8.dp, vertical = 2.dp))
}

fun currencyColor(c: Currency): Color = if (c == Currency.UYU) Color(0xFF2F7DE1) else Color(0xFF239B56)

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
    Tab.SAVINGS -> SavingsIcon
    Tab.EXPENSES -> ReceiptIcon
    Tab.DOCUMENTS -> FolderIcon
    Tab.SETTINGS -> Icons.Default.Settings
    Tab.MARKETS -> MarketsIcon
}

fun svgIcon(name: String, path: String) = androidx.compose.ui.graphics.vector.ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(
        androidx.compose.ui.graphics.vector.PathParser().parsePathString(path).toNodes(),
        fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black),
    ).build()

private val EyeIcon = svgIcon("Ver", "M12,4.5C7,4.5 2.73,7.61 1,12c1.73,4.39 6,7.5 11,7.5s9.27,-3.11 11,-7.5c-1.73,-4.39 -6,-7.5 -11,-7.5zM12,17c-2.76,0 -5,-2.24 -5,-5s2.24,-5 5,-5 5,2.24 5,5 -2.24,5 -5,5zM12,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3 3,-1.34 3,-3 -1.34,-3 -3,-3z")
private val EyeOffIcon = svgIcon("Ocultar", "M12,7c2.76,0 5,2.24 5,5 0,0.65 -0.13,1.26 -0.36,1.83l2.92,2.92c1.51,-1.26 2.7,-2.89 3.43,-4.75 -1.73,-4.39 -6,-7.5 -11,-7.5 -1.4,0 -2.74,0.25 -3.98,0.7l2.16,2.16C10.74,7.13 11.35,7 12,7zM2,4.27l2.28,2.28 0.46,0.46C3.08,8.3 1.78,10.02 1,12c1.73,4.39 6,7.5 11,7.5 1.55,0 3.03,-0.3 4.38,-0.84l0.42,0.42L19.73,22 21,20.73 3.27,3 2,4.27zM7.53,9.8l1.55,1.55c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.66 1.34,3 3,3 0.22,0 0.44,-0.03 0.65,-0.08l1.55,1.55c-0.67,0.33 -1.41,0.53 -2.2,0.53 -2.76,0 -5,-2.24 -5,-5 0,-0.79 0.2,-1.53 0.53,-2.2zM11.84,9.02l3.15,3.15 0.02,-0.16c0,-1.66 -1.34,-3 -3,-3l-0.17,0.01z")

/** Alcancía (el ícono «Savings» de Material). */
private val SavingsIcon = androidx.compose.ui.graphics.vector.ImageVector.Builder("Ahorros", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        androidx.compose.ui.graphics.vector.PathParser().parsePathString(
            "M19.83,7.5l-2.27,-2.27c0.07,-0.42 0.18,-0.81 0.32,-1.15C17.96,3.9 18,3.71 18,3.5C18,2.67 17.33,2 16.5,2c-1.64,0 -3.09,0.79 -4,2l-5,0C4.46,4 2,6.46 2,9.5S4.5,21 4.5,21l5.5,0l0,-2l2,0l0,2l5.5,0l1.68,-5.59L22,14.47L22,7.5L19.83,7.5zM13,9L8,9L8,7l5,0L13,9zM16,11c-0.55,0 -1,-0.45 -1,-1c0,-0.55 0.45,-1 1,-1s1,0.45 1,1C17,10.55 16.55,11 16,11z"
        ).toNodes(),
        fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black),
    ).build()

private val MarketsIcon = androidx.compose.ui.graphics.vector.ImageVector.Builder("Mercados", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        androidx.compose.ui.graphics.vector.PathParser().parsePathString(
            "M16,6l2.29,2.29l-4.88,4.88l-4,-4L2,16.59L3.41,18l6,-6l4,4l6.3,-6.29L22,12V6z"
        ).toNodes(),
        fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black),
    ).build()
