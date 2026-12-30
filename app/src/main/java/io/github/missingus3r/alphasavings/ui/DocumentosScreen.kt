package io.github.missingus3r.alphasavings.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import io.github.missingus3r.alphasavings.App
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Doc
import io.github.missingus3r.alphasavings.data.DocFile
import io.github.missingus3r.alphasavings.data.DocKind
import io.github.missingus3r.alphasavings.data.DocsCopy
import io.github.missingus3r.alphasavings.logic.AmountGroup
import io.github.missingus3r.alphasavings.logic.Calc
import kotlinx.coroutines.launch
import java.io.File
import kotlin.coroutines.cancellation.CancellationException
import io.github.missingus3r.alphasavings.logic.Documents as D
import io.github.missingus3r.alphasavings.logic.Expenses as X

/** Lo que se está mirando en Documentos. Sobrevive al cambiar de pestaña. */
object DocUi {
    var section by mutableStateOf(DocKind.SALARY)
    var query by mutableStateOf("")
    /** Año elegido en Tarjetas (null = el último). */
    var year by mutableStateOf<String?>(null)
    /** Años de la lista que se tocaron: sin tocar, está abierto solo el más nuevo (o todos, si se busca algo). */
    var touched by mutableStateOf<Map<String, Boolean>>(emptyMap())
}

private const val FOLD_PREF = "docsFolded"
/** Lugar de «Documentos» en la lista (0 = las secciones, 1 = los números). */
private const val LIST_AT = 2

private fun pesos(v: Double) = secretMoney(v, Currency.UYU)
private fun free(s: String) = if (Privacy.hidden) D.maskNumbers(s) else s

/**
 * Pestaña Documentos: recibos de sueldo, resúmenes de tarjeta, estados de la AFAP y comprobantes. Cada sección tiene
 * arriba sus números y abajo los documentos por año, para abrir cada archivo. Es de solo lectura.
 */
@Composable
fun DocumentosScreen(app: App, usd: Double, pad: PaddingValues) {
    val copy by app.docs.copy.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var folded by remember { mutableStateOf(app.prefs.getStringSet(FOLD_PREF, emptySet())!!.toSet()) }
    var opening by remember { mutableStateOf<String?>(null) }
    DocumentosContent(copy, usd, pad, folded,
        onFold = { k ->
            folded = if (k in folded) folded - k else folded + k
            app.prefs.edit().putStringSet(FOLD_PREF, folded).apply()
        },
        opening = opening,
        onOpen = { f ->
            // De a uno: si se toca otro mientras baja, no se abren dos visores.
            if (opening == null) {
                opening = f.id
                scope.launch {
                    val error = try {
                        view(ctx, app.docFiles.get(f), f.mime)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        "No se pudo abrir: ${e.message ?: e.javaClass.simpleName}"
                    } finally {
                        opening = null
                    }
                    if (error != null) Toast.makeText(ctx, error, Toast.LENGTH_LONG).show()
                }
            }
        })
}

/** Lo abre con el visor del teléfono (permiso de lectura solo para ese archivo). Devuelve el problema, si hubo. */
private fun view(ctx: Context, file: File, mime: String): String? {
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".documentos", file)
    return try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        null
    } catch (e: ActivityNotFoundException) {
        "No hay ninguna app para abrir " + when { mime == "application/pdf" -> "PDF."; mime.startsWith("image/") -> "fotos."; else -> "planillas." }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DocumentosContent(
    copy: DocsCopy, usd: Double, pad: PaddingValues, folded: Set<String>, onFold: (String) -> Unit,
    opening: String?, onOpen: (DocFile) -> Unit,
) {
    val p = LocalPalette.current
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val section = DocUi.section
    val query = DocUi.query
    val counts = remember(copy) { copy.documents.filter { !it.deleted }.groupingBy { it.kind }.eachCount() }
    val found = remember(copy, section, query) { D.findDocs(copy.documents, section, query) }
    val groups = remember(found) { D.byYear(found) }
    /** Desde una barra: buscar sus documentos y bajar hasta la lista. */
    val showDocs: (String) -> Unit = { q ->
        DocUi.query = q
        scope.launch { listState.animateScrollToItem(LIST_AT) }
    }

    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize().imePadding(),
    ) {
        item(key = "sections") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                D.SECTIONS.forEach { (k, name) ->
                    Chip("$name ${counts[k] ?: 0}", section == k) {
                        DocUi.section = k
                        DocUi.query = ""
                        scope.launch { listState.scrollToItem(0) }
                    }
                }
            }
        }
        item(key = "numbers") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (section) {
                    DocKind.SALARY -> Salary(copy, usd, "salary" in folded, { onFold("salary") }, showDocs)
                    DocKind.CARD -> Cards(copy, usd, "cards" in folded, { onFold("cards") }, showDocs)
                    DocKind.AFAP -> Afap(copy, usd, "afap" in folded, { onFold("afap") }, showDocs)
                    DocKind.RECEIPT -> {}
                }
            }
        }
        item(key = "listHead") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column {
                    Text("Documentos", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(if (query.isBlank()) "${found.size} en total" else "${found.size} con esa búsqueda", color = p.muted, fontSize = 12.sp)
                }
                OutlinedTextField(query, { DocUi.query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Buscar por mes, lugar o monto", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingIcon = { Icon(Icons.Default.Search, null, tint = p.muted) },
                    trailingIcon = if (query.isEmpty()) null else ({
                        IconButton(onClick = { DocUi.query = "" }) { Icon(Icons.Default.Close, "Borrar la búsqueda", tint = p.muted) }
                    }))
            }
        }
        if (groups.isEmpty()) item(key = "none") {
            Hint(if (query.isBlank()) "Todavía no hay documentos de este tipo. Se cargan desde la PC y aparecen al sincronizar." else "Ningún documento tiene eso.")
        }
        groups.forEachIndexed { i, g ->
            val key = "$section:${if (query.isBlank()) "" else "q"}:${g.year}"
            val isOpen = DocUi.touched[key] ?: (query.isNotBlank() || i == 0)
            item(key = "y$key") {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                    .clickable { DocUi.touched += key to !isOpen }.padding(vertical = 6.dp)) {
                    Icon(if (isOpen) ChevronUp else ChevronDown, if (isOpen) "Plegar" else "Mostrar", tint = p.muted)
                    Spacer(Modifier.width(6.dp))
                    Text(g.year, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.width(8.dp))
                    Text("${g.docs.size}", color = p.muted, fontSize = 13.sp)
                }
            }
            if (isOpen) items(g.docs, key = { "d" + it.id }) { DocRow(it, opening, onOpen) }
        }
    }
}

// ---- Piezas de las tres secciones con números.

/** El número grande de la sección, con su equivalente en dólares, y los datos que lo acompañan. */
@Composable
private fun Hero(label: String, value: Double, usd: Double, facts: @Composable () -> Unit) {
    val p = LocalPalette.current
    val on = p.onAccent
    val big = pesos(value)
    val size = when { big.length <= 10 -> 40.sp; big.length <= 13 -> 34.sp; else -> 28.sp }
    val shade = lerp(p.accent, if (on == Color.White) Color.Black else Color.White, 0.18f)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Brush.linearGradient(listOf(p.accent, shade)))
        .padding(horizontal = 18.dp, vertical = 16.dp)) {
        Text(label, color = on.copy(alpha = 0.8f), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Text(big, color = on, fontSize = size, fontWeight = FontWeight.ExtraBold, maxLines = 1, lineHeight = size)
        if (usd > 0) Text(secretMoney(Calc.convert(value, Currency.UYU, Currency.USD, usd), Currency.USD) + " al dólar de hoy",
            color = on, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
    GCard { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { facts() } }
}

private data class Part(val name: String, val color: Color, val value: Double)
private data class Bar(val key: String, val label: String, val name: String, val parts: List<Part>, val total: Double, val query: String, val note: String? = null)

/** Una barra por período, con una o más partes apiladas. Al tocar una, arriba se ve su detalle. */
@Composable
private fun Bars(bars: List<Bar>, onDocs: (String) -> Unit) {
    if (bars.isEmpty()) return
    val p = LocalPalette.current
    var picked by remember(bars.map { it.key }) { mutableStateOf(bars.last().key) }
    val sel = bars.firstOrNull { it.key == picked } ?: bars.last()
    val max = maxOf(1.0, bars.maxOf { it.total })
    val chartH = 130.dp
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(sel.name, color = p.muted, fontSize = 13.sp)
                    Text(pesos(sel.total), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
                Chip("Ver documentos", false) { onDocs(sel.query) }
            }
            if (sel.parts.size > 1) sel.parts.forEach { x ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Swatch(x.color, 8.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(x.name, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(pesos(x.value), fontSize = 13.sp)
                }
            }
            sel.note?.let { Text(it, color = p.muted, fontSize = 12.sp) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            bars.forEach { b ->
                val isSel = b.key == sel.key
                Column(Modifier.weight(1f).clip(RoundedCornerShape(6.dp)).background(if (isSel) p.accent.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable { picked = b.key }.semantics { contentDescription = "${b.name}: ${pesos(b.total)}" },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Column(Modifier.height(chartH).fillMaxWidth().padding(horizontal = 3.dp), verticalArrangement = Arrangement.Bottom) {
                        // La primera parte (la que más pesa) va abajo.
                        val parts = b.parts.filter { it.value > 0 }.reversed()
                        val scale = chartH.value * (maxOf(0.0, b.total) / max) / maxOf(1.0, parts.sumOf { it.value })
                        parts.forEachIndexed { i, x ->
                            Box(Modifier.fillMaxWidth().height((x.value * scale).toFloat().dp)
                                .clip(if (i == 0) RoundedCornerShape(topStart = 3.dp, topEnd = 3.dp) else RoundedCornerShape(0.dp)).background(x.color))
                        }
                    }
                    Text(b.label, fontSize = 10.sp, lineHeight = 12.sp, textAlign = TextAlign.Center, maxLines = 2, softWrap = false,
                        color = if (isSel) p.accentText else p.muted, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                }
            }
        }
    }
}

/** Tabla que se corre de costado: la primera columna a la izquierda y el resto a la derecha; `bold`, la que importa. */
@Composable
private fun Table(heads: List<String>, widths: List<Dp>, bold: Int, rows: List<List<String>>) {
    val p = LocalPalette.current
    Column(Modifier.horizontalScroll(rememberScrollState())) {
        (listOf(heads) + rows).forEachIndexed { r, cells ->
            Row(Modifier.padding(vertical = if (r == 0) 4.dp else 7.dp)) {
                cells.forEachIndexed { i, v ->
                    Text(v, maxLines = if (r == 0) 2 else 1, fontSize = if (r == 0) 12.sp else 13.sp, color = if (r == 0) p.muted else p.text,
                        fontWeight = if (r == 0 || i == bold) FontWeight.Bold else FontWeight.Normal,
                        textAlign = if (i == 0) TextAlign.Start else TextAlign.End, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(widths[i]))
                }
            }
        }
    }
}

// ---- Sueldo.

@Composable
private fun Salary(copy: DocsCopy, usd: Double, folded: Boolean, onFold: () -> Unit, onDocs: (String) -> Unit) {
    val p = LocalPalette.current
    val rows = remember(copy) { D.salaryRows(copy.metric("sueldo")?.years.orEmpty()) }
    val last = remember(copy) { D.lastSalary(copy.documents) }
    val lastYear = rows.lastOrNull()
    if (last != null) Hero("Último sueldo, ${X.monthLabel(last.month)}: lo que se cobró", last.amounts.firstOrNull()?.value ?: 0.0, usd) {
        listOf("Nominal", "Descuentos").forEach { l ->
            last.amounts.firstOrNull { it.label == l }?.let { Fact(l, secretMoney(it.value, it.currency), p.text) }
        }
        if (lastYear != null) {
            Fact("Cobrado en ${lastYear.year.year}", pesos(lastYear.year.net), p.text)
            Fact("Promedio por mes en ${lastYear.year.year}", pesos(lastYear.avg), p.text)
        }
    }
    if (rows.isEmpty()) return
    GHeader("Cobrado por año", folded, onFold, note = "líquido, con aguinaldos, bonos y devoluciones")
    if (!folded) GCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Bars(rows.map { r ->
                val y = r.year
                Bar("${y.year}", if (rows.size > 8) "’" + "${y.year}".takeLast(2) else "${y.year}", "${y.year}" + (if (y.stage.isNullOrBlank()) "" else ", ${y.stage}"),
                    listOf(Part("Cobrado", currencyColor(Currency.UYU), y.net)), y.net, "${y.year}",
                    "${pesos(r.avg)} por mes (${y.months} ${if (y.months == 1) "mes" else "meses"})")
            }, onDocs)
            Table(listOf("Año", "Meses", "Cobrado", "Promedio por mes", "Cambio del promedio"), listOf(40.dp, 46.dp, 88.dp, 78.dp, 70.dp), 2,
                rows.reversed().map { r -> listOf("${r.year.year}", "${r.year.months}", pesos(r.year.net), pesos(r.avg), r.change?.let { Calc.percent(it * 100) } ?: "—") })
        }
    }
}

// ---- Tarjetas.

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Cards(copy: DocsCopy, usd: Double, folded: Boolean, onFold: () -> Unit, onDocs: (String) -> Unit) {
    val p = LocalPalette.current
    val metric = copy.metric("tarjetas")
    val months = metric?.months.orEmpty()
    val last = months.lastOrNull() ?: return
    val years = months.map { it.month.take(4) }.distinct()
    val year = DocUi.year?.takeIf { it in years } ?: years.last()
    val shown = months.filter { it.month.startsWith(year) }
    val order = remember(copy, usd) { D.cardOrder(months, usd) }
    val palette = if (p.dark) CAT_DARK else CAT_LIGHT
    val color: (String) -> Color = { n -> palette.getOrNull(order.indexOf(n)) ?: p.muted }

    Hero("Gastos con tarjeta en ${X.monthLabel(last.month)}" + (if (last.missing.isEmpty()) "" else " (falta el resumen de ${last.missing.joinToString(" y ")})"),
        D.monthTotal(last, usd), usd) {
        metric?.balances.orEmpty().forEach { b ->
            Fact("${b.name}, a pagar en el resumen de ${X.MONTHS_SHORT[X.monthNum(b.month) - 1]}" + (b.due?.let { " (vence ${D.shortDate(it)})" } ?: ""),
                pesos(b.uyu) + (if (b.usd != 0.0) " + " + secretMoney(b.usd, Currency.USD) else ""), p.text)
        }
    }
    GHeader("Gastos con tarjeta en $year", folded, onFold, note = "sin los pagos; los dólares, al dólar de hoy")
    if (folded) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        years.forEach { y -> Chip(y, y == year) { DocUi.year = y } }
    }
    val total = shown.sumOf { D.monthTotal(it, usd) }
    val financial = shown.sumOf { D.inPesos(it.financial, usd) }
    val top = shown.maxByOrNull { D.monthTotal(it, usd) }
    GCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("Total del año", pesos(total), secretMoney(Calc.convert(total, Currency.UYU, Currency.USD, usd), Currency.USD), Modifier.weight(1f))
                Stat("Promedio por mes", pesos(total / maxOf(1, shown.size)), "${shown.size} ${if (shown.size == 1) "mes" else "meses"}", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Stat("Mes con más gasto", pesos(top?.let { D.monthTotal(it, usd) } ?: 0.0), top?.let { X.monthLabel(it.month) } ?: "", Modifier.weight(1f))
                Stat("Intereses y comisiones", pesos(financial), if (total > 0) "${Math.round(financial / total * 100)} % del total" else "", Modifier.weight(1f))
            }
            Bars(shown.map { m ->
                val label = X.monthLabel(m.month)
                Bar(m.month, X.MONTHS_SHORT[X.monthNum(m.month) - 1], label.replaceFirstChar { it.uppercase() },
                    order.flatMap { n -> m.cards.filter { it.name == n }.map { Part(n, color(n), D.inPesos(it, usd)) } }, D.monthTotal(m, usd), label,
                    if (m.missing.isEmpty()) null else "Falta el resumen de ${m.missing.joinToString(" y ")}")
            }, onDocs)
            D.missingLabel(shown).takeIf { it.isNotEmpty() }?.let {
                Text("Faltan resúmenes, así que esos meses dan menos de lo real: $it.", color = p.muted, fontSize = 12.sp)
            }
            ShareList("Por tipo de gasto", D.cardShares(shown, usd) { it.categories }, noCount = true)
            ShareList("Por tarjeta", D.cardShares(shown, usd) { it.cards }, color, noCount = true)
        }
    }
}

// ---- AFAP.

@Composable
private fun Afap(copy: DocsCopy, usd: Double, folded: Boolean, onFold: () -> Unit, onDocs: (String) -> Unit) {
    val p = LocalPalette.current
    val points = copy.metric("afap")?.points.orEmpty()
    val last = points.lastOrNull() ?: return
    val t = D.afapTotals(points)
    Hero("Saldo en la AFAP al ${D.longDate(last.date)}", last.balance, usd) {
        Fact("Aportado desde ${X.monthLabel(points.first().date.take(7))}", pesos(t.contributed), p.text)
        Fact("Rentabilidad", pesos(t.gain), if (t.gain >= 0) p.up else p.down)
        Fact("Comisiones y seguro", pesos(t.fees), p.text)
    }
    GHeader("Saldo por semestre", folded, onFold, note = "en pesos de cada momento")
    if (!folded) GCard {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Bars(points.map { x ->
                Bar(x.date, X.MONTHS_SHORT[X.monthNum(x.date) - 1] + "\n" + x.date.substring(2, 4), "Saldo al ${D.longDate(x.date)}",
                    listOf(Part("Saldo", currencyColor(Currency.UYU), x.balance)), x.balance, X.monthLabel(x.date.take(7)))
            }, onDocs)
            Table(listOf("Semestre hasta", "Aportes", "Rentabilidad", "Comisiones y seguro", "Saldo"), listOf(116.dp, 92.dp, 92.dp, 92.dp, 104.dp), 4,
                points.reversed().map { x -> listOf(X.monthLabel(x.date.take(7)), pesos(x.contributed), pesos(x.gain), pesos(x.fees), pesos(x.balance)) })
        }
    }
}

// ---- La lista.

private fun dateWord(k: DocKind) = when (k) { DocKind.SALARY -> "cobrado el"; DocKind.CARD -> "vence el"; DocKind.AFAP -> "al"; DocKind.RECEIPT -> "del" }

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DocRow(d: Doc, opening: String?, onOpen: (DocFile) -> Unit) {
    val p = LocalPalette.current
    val groups = D.amountGroups(d)
    fun sum(g: AmountGroup) = g.amounts.joinToString(" + ") { secretMoney(it.value, it.currency) }
    // En Tarjetas todos se llaman igual: el título es la tarjeta.
    val (name, sub) = if (d.kind == DocKind.CARD) d.entity to d.title else free(d.title) to d.entity
    GCard {
        Row {
            Text(X.MONTHS_SHORT[X.monthNum(d.month) - 1], color = p.muted, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(38.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(sub + (d.date?.let { ", ${dateWord(d.kind)} ${D.shortDate(it)}" } ?: ""), color = p.muted, fontSize = 12.sp)
                groups.forEachIndexed { i, g ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(g.label, color = p.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(8.dp))
                        Text(sum(g), fontSize = if (i == 0) 16.sp else 13.sp, fontWeight = if (i == 0) FontWeight.Bold else FontWeight.Normal)
                    }
                }
                if (d.note.isNotBlank()) Text(free(d.note), color = p.muted, fontSize = 12.sp, fontStyle = FontStyle.Italic)
                if (d.files.isNotEmpty()) FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    d.files.forEachIndexed { i, f ->
                        val label = D.fileLabel(d.files, i)
                        Text(if (opening == f.id) "Abriendo…" else "Abrir $label", color = p.accentText, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(RoundedCornerShape(50)).background(p.muted.copy(alpha = 0.15f)).clickable(enabled = opening == null) { onOpen(f) }
                                .semantics { contentDescription = "Abrir $label de $name, ${X.monthLabel(d.month)}" }.padding(horizontal = 14.dp, vertical = 8.dp))
                    }
                }
            }
        }
    }
}

/** Una carpeta (el ícono «Folder» de Material), para la pestaña Documentos. */
val FolderIcon = svgIcon("Documentos", "M9.17,6l2,2H20v10H4V6h5.17M10,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z")
