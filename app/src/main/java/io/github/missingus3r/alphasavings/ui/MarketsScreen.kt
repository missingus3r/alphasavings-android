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
fun MarketsScreen(app: App, uyuPerUsd: Double, pad: PaddingValues) {
    val p = LocalPalette.current
    val quotes by app.markets.quotes.collectAsState()
    val live by app.markets.live.collectAsState()

    DisposableEffect(Unit) {
        app.markets.start(app.scope)
        onDispose { app.markets.stop() }
    }

    val groups = Markets.SYMBOLS.groupBy { it.group }
    LazyVerticalGrid(
        columns = GridCells.Adaptive(330.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                LiveDot("Binance", live["binance"] == true)
                LiveDot("Yahoo", live["yahoo"] == true)
                Text("Dólar ${Calc.money(uyuPerUsd, Currency.UYU)}", color = p.muted, fontSize = 13.sp)
            }
        }
        groups.forEach { (group, syms) ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(group, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 10.dp))
            }
            item(key = group) {
                FlatCard {
                    Column {
                        syms.forEachIndexed { i, s ->
                            if (i > 0) androidx.compose.material3.HorizontalDivider(color = p.bg, modifier = Modifier.padding(vertical = 8.dp))
                            QuoteRow(s, quotes[s.id], uyuPerUsd)
                        }
                    }
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Cripto: cambio en 24 h. Bolsa y metales: cambio del día. Precios en dólares.",
                color = p.muted, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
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
