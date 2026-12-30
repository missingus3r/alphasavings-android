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
import io.github.missingus3r.alphasavings.logic.Documents as D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Los mismos casos que `documents.test.ts` del escritorio. */
class DocumentsTest {
    private fun file(name: String, mime: String = "application/pdf") = DocFile(name, name, mime, 1)
    private fun doc(id: String, month: String = "2026-01", kind: DocKind = DocKind.SALARY) = Doc(id, kind, "Empresa Azul", "Sueldo", month, updatedAt = 1)

    private val docs = listOf(
        doc("a", "2025-12").copy(date = "2025-12-30", amounts = listOf(DocAmount("Líquido", 45678.0))),
        doc("b", "2026-02").copy(title = "Aguinaldo", date = "2026-02-15"),
        doc("c").copy(files = listOf(file("Liquidación enero.pdf"))),
        doc("d").copy(deleted = true),
        doc("e", kind = DocKind.CARD),
    )
    private fun ids(q: String) = D.findDocs(docs, DocKind.SALARY, q).map { it.id }

    @Test fun newestFirstWithoutDeleted() {
        assertEquals(listOf("b", "c", "a"), ids(""))
        assertEquals(listOf("2026" to 2, "2025" to 1), D.byYear(D.findDocs(docs, DocKind.SALARY, "")).map { it.year to it.docs.size })
    }

    @Test fun searchesByMonthPlaceFileOrAmount() {
        assertEquals(listOf("a"), ids("diciembre de 2025"))
        assertEquals(listOf("b"), ids("AZUL aguinaldo"))
        assertEquals(listOf("c"), ids("liquidacion"))
        assertEquals(listOf("a"), ids("45.678"))
        assertEquals(listOf("a"), ids("45678"))
        assertEquals(emptyList<String>(), ids("azul nada"))
    }

    @Test fun searchesAmountsWithCents() {
        val d = listOf(doc("x").copy(amounts = listOf(DocAmount("Total", 1234.5))))
        for (q in listOf("1234,5", "1234.5", "1.234,5")) assertEquals(q, 1, D.findDocs(d, DocKind.SALARY, q).size)
    }

    @Test fun lastSalaryIsNotTheBonus() {
        assertEquals("c", D.lastSalary(docs)?.id)
        assertNull(D.lastSalary(emptyList()))
    }

    @Test fun amountsGroupedByLabelInOrder() {
        val d = doc("x").copy(amounts = listOf(DocAmount("Total", 1.0), DocAmount("Total", 2.0, Currency.USD), DocAmount("Mínimo", 3.0)))
        assertEquals(listOf("Total" to listOf(1.0, 2.0), "Mínimo" to listOf(3.0)), D.amountGroups(d).map { g -> g.label to g.amounts.map { it.value } })
        assertEquals(0, D.amountGroups(doc("y")).size)
    }

    @Test fun fileLabels() {
        val fs = listOf(file("a"), file("b", "image/jpeg"), file("c", "image/png"), file("d", "text/csv"))
        assertEquals(listOf("PDF", "foto 1", "foto 2", "planilla"), fs.indices.map { D.fileLabel(fs, it) })
    }

    @Test fun hiddenTextsShowNoAmounts() =
        assertEquals("Ajuste: $•••• en vez de ••••, más US$ •••• (3 de 12)", D.maskNumbers("Ajuste: $33.229,50 en vez de 26437, más US$ 85 (3 de 12)"))

    @Test fun dates() {
        assertEquals("30 de junio de 2026", D.longDate("2026-06-30"))
        assertEquals("7/1/2027", D.shortDate("2027-01-07"))
    }

    @Test fun salaryChangeOnlyAgainstThePreviousYear() {
        val r = D.salaryRows(listOf(SalaryYear(2026, 12, 2400.0), SalaryYear(2025, 6, 600.0), SalaryYear(2020, 12, 1200.0)))
        assertEquals(listOf(Triple(2020, 100.0, null), Triple(2025, 100.0, null), Triple(2026, 200.0, 1.0)), r.map { Triple(it.year.year, it.avg, it.change) })
    }

    private val months = listOf(
        CardMonth("2026-03", listOf(CardPart("Roja", 100.0), CardPart("Gris", usd = 10.0)),
            listOf(CardPart("Súper", 120.0, 10.0), CardPart("Devoluciones", -20.0)), CardPart(uyu = 5.0)),
        CardMonth("2026-04", listOf(CardPart("Roja", 50.0)), listOf(CardPart("Súper", 50.0)), missing = listOf("Gris")),
    )

    @Test fun cardTotalsOrderAndShares() {
        assertEquals(listOf(500.0, 50.0), months.map { D.monthTotal(it, 40.0) })
        assertEquals(listOf("Gris", "Roja"), D.cardOrder(months, 40.0))
        val s = D.cardShares(months, 40.0) { it.categories }
        assertEquals(listOf(Triple("Súper", 570.0, 1.0), Triple("Devoluciones", -20.0, 0.0)), s.map { Triple(it.key, it.value, it.share) })
        assertEquals("Gris (abr)", D.missingLabel(months))
    }

    @Test fun afapTotals() =
        assertEquals(AfapTotals(100.0, 5.0, -10.0), D.afapTotals(listOf(AfapPoint("2026-06-30", 95.0, 100.0, 5.0, -10.0))))
}
