package io.github.missingus3r.alphasavings.logic

import io.github.missingus3r.alphasavings.data.AfapPoint
import io.github.missingus3r.alphasavings.data.CardMonth
import io.github.missingus3r.alphasavings.data.CardPart
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Doc
import io.github.missingus3r.alphasavings.data.DocAmount
import io.github.missingus3r.alphasavings.data.DocFile
import io.github.missingus3r.alphasavings.data.DocKind
import io.github.missingus3r.alphasavings.data.SalaryYear
import java.text.Collator
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.text.Normalizer
import java.util.Locale

data class AmountGroup(val label: String, val amounts: List<DocAmount>)
data class DocYear(val year: String, val docs: List<Doc>)

/** Un año de sueldo con su promedio por mes y cuánto cambió respecto al año anterior (null si no hay). */
data class SalaryRow(val year: SalaryYear, val avg: Double, val change: Double?)
data class AfapTotals(val contributed: Double, val gain: Double, val fees: Double)

/**
 * Documentos: búsqueda, agrupado por año y las cuentas de cada sección. Todo puro, calco de `documents.ts` del
 * escritorio (sus pruebas están copiadas en `DocumentsTest.kt`): si cambia uno, cambiar el otro.
 */
object Documents {
    val SECTIONS = listOf(DocKind.SALARY to "Sueldo", DocKind.CARD to "Tarjetas", DocKind.AFAP to "AFAP", DocKind.RECEIPT to "Comprobantes")

    private val collator: Collator = Collator.getInstance(Locale.forLanguageTag("es"))
    private val MARKS = Regex("[\\u0300-\\u036f]")

    /** Sin mayúsculas ni tildes, para buscar. */
    fun plainText(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")

    // DecimalFormat no se puede usar desde dos hilos a la vez: uno por llamada a la búsqueda.
    private fun number(pattern: String) = DecimalFormat(pattern, DecimalFormatSymbols(Locale.ROOT).apply {
        groupingSeparator = '.'; decimalSeparator = ','
    })

    private fun haystack(d: Doc, plain: DecimalFormat, grouped: DecimalFormat): String = plainText(
        (listOf(d.title, d.entity, d.month, Expenses.monthLabel(d.month), d.note) + d.files.map { it.name } +
            // El monto escrito de las tres maneras: 45678.5, 45678,5 y 45.678,5.
            d.amounts.flatMap { a -> plain.format(a.value).let { listOf(it, it.replace(',', '.'), grouped.format(a.value)) } }).joinToString(" "),
    )

    /** Los de una sección que tienen todas las palabras buscadas, del más nuevo al más viejo. */
    fun findDocs(docs: List<Doc>, kind: DocKind, query: String): List<Doc> {
        val words = plainText(query).split(Regex("\\s+")).filter { it.isNotEmpty() && it != "de" && it != "del" }
        val plain = number("0.##"); val grouped = number("#,##0.##")
        return docs.filter { !it.deleted && it.kind == kind }
            .filter { d -> words.isEmpty() || haystack(d, plain, grouped).let { h -> words.all { it in h } } }
            .sortedWith(compareByDescending<Doc> { it.month }.thenByDescending { it.date ?: "" }.thenBy(collator) { it.entity }.thenBy { it.id })
    }

    fun byYear(docs: List<Doc>): List<DocYear> =
        docs.groupBy { it.month.take(4) }.map { (y, l) -> DocYear(y, l) }.sortedByDescending { it.year }

    /** Los montos juntados por rótulo («Total a pagar»: pesos y dólares), en su orden. El primero va grande. */
    fun amountGroups(d: Doc): List<AmountGroup> = d.amounts.groupBy { it.label }.map { (l, a) -> AmountGroup(l, a) }

    /** «PDF», «foto 2», «planilla»: qué dice el botón de cada archivo (después de «Abrir»). */
    fun fileLabel(files: List<DocFile>, i: Int): String {
        fun type(f: DocFile) = when { f.mime == "application/pdf" -> "PDF"; f.mime.startsWith("image/") -> "foto"; else -> "planilla" }
        val t = type(files[i])
        return if (files.count { type(it) == t } > 1) "$t ${files.take(i + 1).count { type(it) == t }}" else t
    }

    /** El último recibo de sueldo común (sin aguinaldos ni bonos). */
    fun lastSalary(docs: List<Doc>): Doc? = findDocs(docs, DocKind.SALARY, "").firstOrNull { it.title == "Sueldo" }

    fun salaryRows(years: List<SalaryYear>): List<SalaryRow> {
        fun avg(y: SalaryYear) = y.net / maxOf(1, y.months)
        val sorted = years.sortedBy { it.year }
        return sorted.mapIndexed { i, y ->
            val prev = sorted.getOrNull(i - 1)?.takeIf { it.year == y.year - 1 && avg(it) > 0 }
            SalaryRow(y, avg(y), prev?.let { avg(y) / avg(it) - 1 })
        }
    }

    /** Pesos + dólares, todo en pesos. */
    fun inPesos(v: CardPart, usd: Double) = v.uyu + Calc.convert(v.usd, Currency.USD, Currency.UYU, usd)
    fun monthTotal(m: CardMonth, usd: Double) = m.cards.sumOf { inPesos(it, usd) }

    /** Las tarjetas ordenadas por lo gastado en toda la historia: su lugar es su color, y no cambia al elegir año. */
    fun cardOrder(months: List<CardMonth>, usd: Double): List<String> =
        months.flatMap { it.cards }.groupBy { it.name }.mapValues { (_, l) -> l.sumOf { inPesos(it, usd) } }.entries
            .sortedWith { a, b -> b.value.compareTo(a.value).takeIf { it != 0 } ?: collator.compare(a.key, b.key) }.map { it.key }

    /** Reparto por tarjeta o por tipo. Las devoluciones (negativas) van al final y sin porcentaje. */
    fun cardShares(months: List<CardMonth>, usd: Double, parts: (CardMonth) -> List<CardPart>): List<Share> {
        val sums = months.flatMap(parts).groupBy { it.name }.mapValues { (_, l) -> l.sumOf { inPesos(it, usd) } to l.size }
        val total = sums.values.sumOf { maxOf(0.0, it.first) }
        return sums.map { (k, v) -> Share(k, v.first, v.second, if (total > 0) maxOf(0.0, v.first) / total else 0.0) }.sortedByDescending { it.value }
    }

    /** «Verde (dic)»: los resúmenes que faltan cargar en esos meses. */
    fun missingLabel(months: List<CardMonth>): String =
        months.flatMap { m -> m.missing.map { it to Expenses.MONTHS_SHORT[Expenses.monthNum(m.month) - 1] } }
            .groupBy({ it.first }, { it.second }).entries.joinToString(", ") { (n, l) -> "$n (${l.joinToString(", ")})" }

    fun afapTotals(points: List<AfapPoint>) = AfapTotals(points.sumOf { it.contributed }, points.sumOf { it.gain }, points.sumOf { it.fees })

    private val AMOUNT = Regex("(\\$\\s?)\\d[\\d.,]*\\d|(\\$\\s?)\\d|\\d(?:[.,]?\\d){3,}")

    /** Con el ojito cerrado: tapa los montos (con $, o de 4 cifras o más) de un texto libre (nota, título, archivo). */
    fun maskNumbers(s: String): String = AMOUNT.replace(s) { m -> (m.groups[1]?.value ?: m.groups[2]?.value ?: "") + "••••" }

    private fun day(iso: String) = iso.substring(8, 10).toInt()
    /** "2026-06-30" → «30 de junio de 2026». */
    fun longDate(iso: String) = "${day(iso)} de ${Expenses.MONTHS[Expenses.monthNum(iso) - 1]} de ${iso.take(4)}"
    /** "2026-06-30" → «30/6/2026». */
    fun shortDate(iso: String) = "${day(iso)}/${Expenses.monthNum(iso)}/${iso.take(4)}"
}
