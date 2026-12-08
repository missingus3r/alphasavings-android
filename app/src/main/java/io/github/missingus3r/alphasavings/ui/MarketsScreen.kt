package io.github.missingus3r.alphasavings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.clickable
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.missingus3r.alphasavings.App
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Markets
import io.github.missingus3r.alphasavings.data.Quote
import io.github.missingus3r.alphasavings.data.Symbol
import io.github.missingus3r.alphasavings.logic.Calc

/** Lo principal de AlphaMarkets en vivo: cripto, bolsa y metales. Conecta solo mientras se ve. */
@Composable
fun MarketsScreen(app: App, rate: io.github.missingus3r.alphasavings.data.Rate, pad: PaddingValues) {
    val uyuPerUsd = rate.uyuPerUsd
    val p = LocalPalette.current
    val quotes by app.markets.quotes.collectAsState()
    val live by app.markets.live.collectAsState()

    DisposableEffect(Unit) {
        app.markets.start(app.scope)
        onDispose { app.markets.stop() }
    }

    val groups = Markets.SYMBOLS.groupBy { it.group }
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // El gráfico recuerda el último activo y rango elegidos (entre sesiones).
    var selected by remember { mutableStateOf(app.prefs.getString("chartSymbol", null) ?: "bn:BTCUSDT") }
    var folded by remember { mutableStateOf(app.prefs.getStringSet("marketsFolded", emptySet())!!.toSet()) }
    fun toggle(g: String) {
        folded = if (g in folded) folded - g else folded + g
        app.prefs.edit().putStringSet("marketsFolded", folded).apply()
    }
    var history by remember { mutableStateOf<List<Double>>(emptyList()) }
    var span by remember { mutableStateOf(runCatching { Span.valueOf(app.prefs.getString("chartSpan", "D1")!!) }.getOrDefault(Span.D1)) }
    var calc by remember { mutableStateOf(false) }
    // El gráfico se baja al elegir un activo y se refresca cada minuto; el último punto es el precio en vivo.
    androidx.compose.runtime.LaunchedEffect(selected, span) {
        app.prefs.edit().putString("chartSymbol", selected).putString("chartSpan", span.name).apply()
        history = emptyList()
        while (true) {
            history = app.markets.history(selected, span.name)
            kotlinx.coroutines.delay(60_000)
        }
    }
    LazyVerticalGrid(
        state = grid,
        columns = GridCells.Adaptive(330.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
                LiveDot("Binance", live["binance"] == true)
                LiveDot("Yahoo", live["yahoo"] == true)
                Spacer(Modifier.weight(1f))
                androidx.compose.material3.FilledIconButton(onClick = { calc = true },
                    colors = androidx.compose.material3.IconButtonDefaults.filledIconButtonColors(containerColor = p.accent, contentColor = p.onAccent)) {
                    androidx.compose.material3.Icon(CalcIcon, "Calculadora")
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            val sym = Markets.SYMBOLS.find { it.id == selected } ?: Markets.SYMBOLS.first()
            ChartCard(sym, quotes[sym.id], history, span) { span = it }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { GroupHeader("Monedas", "Monedas" in folded) { toggle("Monedas") } }
        if ("Monedas" !in folded) item(key = "monedas") { CurrenciesCard(rate) }

        groups.forEach { (group, syms) ->
            item(span = { GridItemSpan(maxLineSpan) }) { GroupHeader(group, group in folded) { toggle(group) } }
            if (group !in folded) item(key = group) {
                FlatCard {
                    Column {
                        syms.forEachIndexed { i, s ->
                            if (i > 0) androidx.compose.material3.HorizontalDivider(color = p.bg, modifier = Modifier.padding(vertical = 8.dp))
                            Box(Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                                .background(if (s.id == selected) p.accent.copy(alpha = 0.15f) else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable {
                                    selected = s.id
                                    scope.launch { grid.animateScrollToItem(0) }
                                }.padding(horizontal = 4.dp, vertical = 2.dp)) {
                                QuoteRow(s, quotes[s.id], uyuPerUsd)
                            }
                        }
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Tocá un activo para verlo en el gráfico. Monedas: open.er-api.com (la misma cotización que usa Ahorros). Cripto: cambio en 24 h. Bolsa y metales: cambio del día. Precios en dólares.",
                color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
    if (calc) {
      TrackModal()
      androidx.compose.material3.AlertDialog(
        onDismissRequest = { calc = false },
        modifier = Modifier.modalBorder(),
        containerColor = p.card,
        title = { Text("Calculadora") },
        text = { CalculatorBody(rate, quotes) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { calc = false }) { Text("Cerrar") } },
      )
    }
}

private val CalcIcon = androidx.compose.ui.graphics.vector.ImageVector.Builder("Calculadora", 24.dp, 24.dp, 24f, 24f)
    .addPath(
        androidx.compose.ui.graphics.vector.PathParser().parsePathString(
            "M19,3H5C3.9,3 3,3.9 3,5v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V5C21,3.9 20.1,3 19,3zM13.03,7.06L14.09,6l1.41,1.41L16.91,6l1.06,1.06l-1.41,1.41l1.41,1.41l-1.06,1.06L15.5,9.54l-1.41,1.41l-1.06,-1.06l1.41,-1.41L13.03,7.06zM6.25,7.72h5v1.5h-5V7.72zM11.5,16h-2v2H8v-2H6v-1.5h2v-2h1.5v2h2V16zM18,17.25h-5v-1.5h5V17.25zM18,14.75h-5v-1.5h5V14.75z"
        ).toNodes(),
        fill = androidx.compose.ui.graphics.SolidColor(androidx.compose.ui.graphics.Color.Black),
    ).build()

/** Rangos del gráfico. */
enum class Span(val label: String) { D1("24 h"), W1("1 sem"), M1("1 mes"), M3("3 meses"), Y1("1 año"), MAX("Máx") }

/** Gráfico de línea del activo elegido: precio actual, cambio y las últimas 48 h. */
@Composable
private fun ChartCard(s: Symbol, q: Quote?, history: List<Double>, span: Span, onSpan: (Span) -> Unit) {
    val p = LocalPalette.current
    // El último punto es el precio en vivo, así la línea se mueve sola.
    val pts = if (q != null && history.isNotEmpty()) history + q.price else history
    val up = pts.size < 2 || pts.last() >= pts.first()
    val color = if (up) p.up else p.down
    FlatCard {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(s.name, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.weight(1f))
                Text(q?.let { price(it.price) } ?: "…", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }
            if (pts.size >= 2) {
                val ch = (pts.last() - pts.first()) / pts.first() * 100
                Text(span.label + ": " + Calc.percent(ch), color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Span.entries.forEach { sp ->
                    val on = sp == span
                    Text(sp.label, fontSize = 12.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        color = if (on) p.onAccent else p.muted,
                        modifier = Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                            .background(if (on) p.accent else androidx.compose.ui.graphics.Color.Transparent)
                            .clickable { onSpan(sp) }.padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
            Spacer(Modifier.size(8.dp))
            if (pts.size < 2) {
                Box(Modifier.fillMaxWidth().size(160.dp), contentAlignment = Alignment.Center) {
                    Text("Cargando gráfico…", color = p.muted, fontSize = 13.sp)
                }
            } else {
                val lo = pts.min(); val hi = pts.max(); val span = (hi - lo).takeIf { it > 0 } ?: 1.0
                androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().size(160.dp)) {
                    val w = size.width; val h = size.height
                    val path = androidx.compose.ui.graphics.Path()
                    pts.forEachIndexed { i, v ->
                        val x = w * i / (pts.size - 1)
                        val y = h - ((v - lo) / span * (h * 0.9f) + h * 0.05f).toFloat()
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    val fill = androidx.compose.ui.graphics.Path().apply { addPath(path); lineTo(w, h); lineTo(0f, h); close() }
                    drawPath(fill, color.copy(alpha = 0.15f))
                    drawPath(path, color, style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx()))
                }
                Row {
                    Text("mín " + price(lo), color = p.muted, fontSize = 12.sp, modifier = Modifier.weight(1f))
                    Text("máx " + price(hi), color = p.muted, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun LiveDot(name: String, on: Boolean) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(if (on) p.up else p.muted))
        Spacer(Modifier.width(5.dp))
        Text(name + if (on) " en vivo" else "", color = p.muted, fontSize = 13.sp)
    }
}

@Composable
private fun QuoteRow(s: Symbol, q: Quote?, uyuPerUsd: Double) {
    val p = LocalPalette.current
    run {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                val sub = if (q != null && s.perGram) "≈ " + Calc.money(q.price / Markets.GRAMS_PER_TROY_OZ * uyuPerUsd, Currency.UYU) + " el gramo"
                    else s.id.substringAfter(":").removeSuffix("USDT").removePrefix("^")
                Text(sub, color = p.muted, fontSize = 12.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(q?.let { price(it.price) } ?: "…", fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.End)
                    val pct = q?.changePct
                    Text(pct?.let { Calc.percent(it) } ?: "", fontSize = 13.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End,
                        color = if ((pct ?: 0.0) >= 0) p.up else p.down, modifier = Modifier.width(72.dp))
                }
            }
        }
    }
}

/** Precio en dólares con los decimales que hacen falta (XRP 2,1534; BTC 98.123). */
private fun price(v: Double): String {
    val decimals = when { v >= 1000 -> 0; v >= 1 -> 2; else -> 4 }
    val sym = java.text.DecimalFormatSymbols(java.util.Locale.forLanguageTag("es-UY")).apply { groupingSeparator = '.'; decimalSeparator = ',' }
    val pattern = "#,##0" + if (decimals > 0) "." + "0".repeat(decimals) else ""
    return "US$ " + java.text.DecimalFormat(pattern, sym).format(v)
}


/** El dólar en pesos arriba, grande, y el resto de las monedas en pesos y por dólar. */
@Composable
private fun CurrenciesCard(rate: io.github.missingus3r.alphasavings.data.Rate) {
    val p = LocalPalette.current
    val uyu = rate.uyuPerUsd
    FlatCard {
        Column {
            Text("Dólar", color = p.muted, fontSize = 13.sp)
            Text(Calc.money(uyu, Currency.UYU), fontSize = 28.sp, fontWeight = FontWeight.Bold)
            val at = if (rate.at == 0L) "aproximado, sin internet todavía"
                else "actualizado " + java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.getDefault()).format(java.util.Date(rate.at))
            Text(at, color = p.muted, fontSize = 12.sp)
            if (rate.perUsd.isEmpty()) {
                Text("Las otras monedas aparecen con la próxima cotización (tocá ↻ en Ahorros).", color = p.muted, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 8.dp))
            }
            io.github.missingus3r.alphasavings.data.Rates.CURRENCIES
                .filter { (code, _) -> code != "USD" && code != "UYU" && rate.perUsd[code] != null }
                .forEach { (code, name) ->
                    val perUsd = rate.perUsd[code]!!
                    androidx.compose.material3.HorizontalDivider(color = p.bg, modifier = Modifier.padding(vertical = 8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(code + " · " + num(perUsd) + " por dólar", color = p.muted, fontSize = 12.sp)
                        }
                        Text(Calc.money(uyu / perUsd, Currency.UYU), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                }
        }
    }
}

/** Un activo de la calculadora y cuántos dólares vale una unidad (null si todavía no hay precio). */
private data class Asset(val code: String, val name: String, val usd: Double?)

private fun assets(rate: io.github.missingus3r.alphasavings.data.Rate, quotes: Map<String, Quote>): List<Asset> {
    val cur = io.github.missingus3r.alphasavings.data.Rates.CURRENCIES.map { (code, name) ->
        val per = when (code) { "USD" -> 1.0; "UYU" -> rate.uyuPerUsd; else -> rate.perUsd[code] }
        Asset(code, name, per?.let { 1 / it })
    }
    val other = Markets.SYMBOLS.filter { it.group != "Bolsa" && it.id != "yf:HG=F" }.map { s ->
        val q = quotes[s.id]?.price
        if (s.perGram) Asset(s.id, s.name + " (gramo)", q?.let { it / Markets.GRAMS_PER_TROY_OZ })
        else Asset(s.id, s.name, q)
    }
    return cur + other
}

@Composable
private fun CalculatorBody(rate: io.github.missingus3r.alphasavings.data.Rate, quotes: Map<String, Quote>) {
    val p = LocalPalette.current
    val list = assets(rate, quotes)
    var fromCode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("USD") }
    var toCode by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("UYU") }
    var text by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("1") }
    val from = list.find { it.code == fromCode } ?: list.first()
    val to = list.find { it.code == toCode } ?: list[1]
    val amount = Calc.parseAmount(text)
    val result = if (amount != null && from.usd != null && to.usd != null) amount * from.usd / to.usd else null

    run {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            androidx.compose.material3.OutlinedTextField(text, { text = it }, label = { Text("Cantidad") }, singleLine = true,
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssetPicker(from, list, Modifier.weight(1f)) { fromCode = it }
                androidx.compose.material3.TextButton(onClick = { val t = fromCode; fromCode = toCode; toCode = t }) { Text("⇄", fontSize = 20.sp) }
                AssetPicker(to, list, Modifier.weight(1f)) { toCode = it }
            }
            Text(
                when {
                    amount == null -> "Escribí una cantidad"
                    result == null -> "Esperando el precio…"
                    else -> num(amount) + " " + from.name + " = " + num(result) + " " + to.name
                },
                fontWeight = FontWeight.Bold, fontSize = 18.sp, color = p.accentText,
            )
        }
    }
}

@Composable
private fun AssetPicker(selected: Asset, list: List<Asset>, modifier: Modifier, onPick: (String) -> Unit) {
    val p = LocalPalette.current
    var open by remember { mutableStateOf(false) }
    Box(modifier) {
        Text(selected.name, fontWeight = FontWeight.Bold, maxLines = 1,
            modifier = Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                .background(p.muted.copy(alpha = 0.15f)).clickable { open = true }.padding(horizontal = 12.dp, vertical = 10.dp))
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }, containerColor = p.card) {
            list.forEach { a ->
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(a.name + if (a.usd == null) "  (sin precio)" else "") },
                    onClick = { onPick(a.code); open = false },
                )
            }
        }
    }
}

/** Número con los decimales que hacen falta (0,000023 BTC; 41,5; 1.234). */
private fun num(v: Double): String {
    val a = kotlin.math.abs(v)
    val decimals = when { a >= 1000 -> 0; a >= 1 -> 2; a >= 0.01 -> 4; else -> 8 }
    val sym = java.text.DecimalFormatSymbols(java.util.Locale.forLanguageTag("es-UY")).apply { groupingSeparator = '.'; decimalSeparator = ',' }
    val pattern = "#,##0" + if (decimals > 0) "." + "#".repeat(decimals) else ""
    return java.text.DecimalFormat(pattern, sym).format(v)
}


/** Título de grupo de Mercados con flechita para plegarlo (se recuerda). */
@Composable
private fun GroupHeader(title: String, folded: Boolean, onToggle: () -> Unit) {
    val p = LocalPalette.current
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)).clickable(onClick = onToggle)) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        androidx.compose.material3.Icon(if (folded) ChevronDown else ChevronUp, if (folded) "Desplegar" else "Plegar",
            tint = p.accentText, modifier = Modifier.padding(horizontal = 8.dp))
    }
}
