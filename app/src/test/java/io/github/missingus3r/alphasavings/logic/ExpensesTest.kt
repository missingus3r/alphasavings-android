package io.github.missingus3r.alphasavings.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Expense
import io.github.missingus3r.alphasavings.data.ExpenseFreq
import io.github.missingus3r.alphasavings.data.ExpenseLists
import io.github.missingus3r.alphasavings.data.Payment
import io.github.missingus3r.alphasavings.data.PaymentStatus
import io.github.missingus3r.alphasavings.data.PricePoint
import io.github.missingus3r.alphasavings.data.Snapshot
import io.github.missingus3r.alphasavings.logic.Expenses as X

/** Los mismos casos que `expenses.test.ts` del escritorio. */
class ExpensesTest {
    private fun exp(
        id: String = "e", name: String = "Gasto", category: String = "Servicios", amount: Double = 100.0,
        currency: Currency = Currency.UYU, auto: Boolean = true, paidWith: String = "", day: String = "",
        freq: ExpenseFreq = ExpenseFreq.MONTHLY, months: List<Int> = emptyList(), from: String = "2026-01", until: String? = null,
        prices: List<PricePoint> = emptyList(), deleted: Boolean = false,
    ) = Expense(id, name, category, amount, currency, approx = false, auto = auto, paidWith = paidWith, day = day, freq = freq,
        months = months, from = from, until = until, prices = prices, deleted = deleted)

    private fun pay(id: String = "e:2026-12", expenseId: String = "e", status: PaymentStatus = PaymentStatus.PAID, amount: Double = 0.0, deleted: Boolean = false) =
        Payment(id, expenseId, "2026-12", status, amount, Currency.UYU, 0, "", 1, deleted)

    private fun snap(expenses: List<Expense>, payments: List<Payment> = emptyList()) = Snapshot(expenses = expenses, payments = payments)
    private val T = "2026-12-09"
    private fun pp(from: String, amount: Double, cur: Currency = Currency.UYU) = PricePoint(from, amount, cur)

    // ---- meses

    @Test fun addsMonthsAcrossTheYear() {
        assertEquals("2027-01", X.addMonths("2026-12", 1))
        assertEquals("2025-12", X.addMonths("2026-01", -1))
        assertEquals(listOf("2026-11", "2026-12", "2027-01", "2027-02"), X.monthsBetween("2026-11", "2027-02"))
        assertEquals("marzo 2026", X.monthLabel("2026-03"))
    }

    @Test fun dueDayIsTheLastNumber() {
        assertEquals(10, X.dueDay("10"))
        assertEquals(20, X.dueDay("18-20"))
        assertEquals(7, X.dueDay("30-31-07"))
        assertNull(X.dueDay(""))
    }

    // ---- en qué meses toca

    @Test fun monthlyAllOrChosenWithinFromUntil() {
        val e = exp(from = "2026-03", until = "2026-10")
        assertFalse(X.applies(e, "2026-02"))
        assertTrue(X.applies(e, "2026-03"))
        assertFalse(X.applies(e, "2026-11"))
        val some = exp(months = listOf(1, 7))
        assertTrue(X.applies(some, "2026-07"))
        assertFalse(X.applies(some, "2026-08"))
    }

    @Test fun eventualAndOnce() {
        assertTrue(X.applies(exp(freq = ExpenseFreq.EVENTUAL, months = listOf(3)), "2027-03"))
        assertFalse(X.applies(exp(freq = ExpenseFreq.EVENTUAL, months = emptyList()), "2027-03"))
        val once = exp(freq = ExpenseFreq.ONCE, from = "2027-05")
        assertTrue(X.applies(once, "2027-05"))
        assertFalse(X.applies(once, "2028-05"))
    }

    @Test fun frequencyTexts() {
        assertEquals("Todos los meses", X.freqLabel(exp()))
        assertEquals("Mensual: ene, jul", X.freqLabel(exp(months = listOf(7, 1))))
        assertEquals("Una vez al año, en marzo", X.freqLabel(exp(freq = ExpenseFreq.EVENTUAL, months = listOf(3))))
        assertEquals("Una vez, marzo 2027", X.freqLabel(exp(freq = ExpenseFreq.ONCE, from = "2027-03")))
    }

    // ---- precios

    @Test fun eachMonthUsesThePriceThenInForce() {
        val e = exp(amount = 600.0, prices = listOf(pp("2026-01", 500.0), pp("2026-09", 600.0)))
        assertEquals(500.0, X.priceAt(e, "2026-08").amount, 0.0)
        assertEquals(600.0, X.priceAt(e, "2026-09").amount, 0.0)
        assertEquals(500.0, X.priceAt(e, "2025-01").amount, 0.0)
    }

    @Test fun withoutHistoryTheCurrentAmount() {
        assertEquals(pp("2026-01", 42.0, Currency.USD), X.priceAt(exp(amount = 42.0, currency = Currency.USD), "2026-05"))
    }

    @Test fun aNewPriceKeepsTheOldAndReplacesTheLater() {
        val e = exp(prices = listOf(pp("2026-01", 500.0), pp("2026-12", 700.0)))
        assertEquals(listOf(pp("2026-01", 500.0), pp("2026-09", 650.0)), X.withPrice(e, 650.0, Currency.UYU, "2026-09"))
        // Desde el principio (o antes): un solo precio.
        assertEquals(listOf(pp("2025-06", 9.0, Currency.USD)), X.withPrice(e, 9.0, Currency.USD, "2025-06"))
    }

    // ---- estado de cada mes

    @Test fun autoIsChargedOnceTheDayPasses() {
        val s = snap(emptyList())
        assertEquals(EntryState.AUTO, X.entryOf(s, exp(day = "5"), "2026-12", T).state)
        assertEquals(EntryState.UPCOMING, X.entryOf(s, exp(day = "20"), "2026-12", T).state)
        assertEquals(EntryState.AUTO, X.entryOf(s, exp(day = ""), "2026-12", T).state)
        assertEquals(EntryState.AUTO, X.entryOf(s, exp(day = "20"), "2026-11", T).state)
    }

    @Test fun manualIsDueLateOrPaidWithTheRealAmount() {
        val m = exp(auto = false, day = "20")
        assertEquals(EntryState.DUE, X.entryOf(snap(emptyList()), m, "2026-12", T).state)
        assertEquals(EntryState.LATE, X.entryOf(snap(emptyList()), exp(auto = false, day = "3"), "2026-12", T).state)
        assertEquals(EntryState.LATE, X.entryOf(snap(emptyList()), m, "2026-11", T).state)
        val paid = X.entryOf(snap(emptyList(), listOf(pay(amount = 123.5))), m, "2026-12", T)
        assertEquals(EntryState.PAID to 123.5, paid.state to paid.amount)
        val skipped = X.entryOf(snap(emptyList(), listOf(pay(status = PaymentStatus.SKIPPED))), m, "2026-12", T)
        assertEquals(EntryState.SKIPPED to 0.0, skipped.state to skipped.amount)
        // Un registro borrado vuelve a lo previsto.
        assertEquals(EntryState.DUE, X.entryOf(snap(emptyList(), listOf(pay(deleted = true, amount = 1.0))), m, "2026-12", T).state)
    }

    // ---- totales

    @Test fun splitsCurrenciesConvertsAndDividesPaidAndPending() {
        val s = snap(listOf(
            exp(id = "a", amount = 1000.0, day = "1"),
            exp(id = "b", amount = 10.0, currency = Currency.USD, day = "25"),
            exp(id = "c", amount = 500.0, auto = false, day = "20"),
            exp(id = "d", amount = 99.0, auto = false),
        ), listOf(pay(id = "d:2026-12", expenseId = "d", status = PaymentStatus.SKIPPED)))
        val t = X.totals(X.entries(s, "2026-12", T), 40.0)
        assertEquals(1500.0, t.uyu, 0.0)
        assertEquals(10.0, t.usd, 0.0)
        assertEquals(1900.0, t.inUYU, 0.0)
        assertEquals(47.5, t.inUSD, 1e-9)
        assertEquals(1000.0, t.paid, 0.0)
        assertEquals(900.0, t.pending, 0.0)
        assertEquals(3, t.count)
    }

    @Test fun sortsByDayAndGroupsByType() {
        val s = snap(listOf(
            exp(id = "a", name = "A", day = "20", category = "IA", amount = 10.0, currency = Currency.USD),
            exp(id = "b", name = "B", day = "2", category = "Servicios", amount = 100.0),
        ))
        val list = X.entries(s, "2026-12", T)
        assertEquals(listOf("b", "a"), list.map { it.expense.id })
        val g = X.groupBy(list, 40.0) { X.categoryOf(it.expense) }
        assertEquals(listOf("IA" to 400.0, "Servicios" to 100.0), g.map { it.key to it.value })
        assertEquals(0.8, g[0].share, 1e-9)
    }

    @Test fun historyStartsAtTheFirstMonthWithExpenses() {
        val s = snap(listOf(exp(from = "2026-11", amount = 10.0), exp(id = "y", freq = ExpenseFreq.EVENTUAL, months = listOf(12), from = "2026-01", amount = 5.0)))
        assertEquals("2026-01", X.firstMonth(s))
        assertEquals(listOf(10.0, 15.0), X.history(s, "2026-11", "2026-12", T, 40.0).map { it.totals.uyu })
    }

    @Test fun categoryColorsFollowTheTypeNotTheMonth() {
        val s = snap(listOf(exp(id = "a", category = "IA", amount = 100.0, currency = Currency.USD), exp(id = "b", category = "Servicios", amount = 100.0)))
        val slots = X.categorySlots(s, 40.0)
        assertEquals(0, slots["IA"])
        assertEquals(1, slots["Servicios"])
    }

    // ---- listas de tipos y tarjetas

    @Test fun withoutSavedListFactoryTypesPlusUsed() {
        val s = snap(listOf(exp(category = "Mascotas", paidWith = "Tarjeta OCA"), exp(id = "b", paidWith = " tarjeta oca ")))
        val l = X.listsOf(s)
        assertEquals("Servicios", l.categories[0])
        assertTrue("Mascotas" in l.categories)
        assertEquals(listOf("Tarjeta OCA"), l.paidWith)
    }

    @Test fun savedListRulesAndAddsWhatIsUsed() {
        val s = snap(listOf(exp(category = "IA"))).copy(expenseLists = listOf(ExpenseLists("listas", listOf("Hogar"), listOf("PayPal"), 1, false)))
        val l = X.listsOf(s)
        assertEquals(listOf("Hogar", "IA"), l.categories)
        assertEquals(listOf("PayPal"), l.paidWith)
    }

    @Test fun whoUsesEachAndAddOrRemoveWithoutRepeating() {
        val s = snap(listOf(exp(paidWith = "PayPal"), exp(id = "b", paidWith = "paypal", deleted = true)))
        assertEquals(1, X.usersOf(s, X.ListKind.PAID_WITH, "PAYPAL").size)
        assertEquals(listOf("A", "B"), X.listWith(listOf("A", "B"), " a ", true))
        assertEquals(listOf("A", "B", "C"), X.listWith(listOf("A", "B"), "C", true))
        assertEquals(listOf("B"), X.listWith(listOf("A", "B"), "a", false))
    }

    // ---- extra del celular: lo que falta en `expenses.test.ts` pero conviene probar.

    @Test fun lateCountsOnlyManualPastItsDay() {
        val s = snap(listOf(exp(id = "a", amount = 100.0, auto = false, day = "3"), exp(id = "b", amount = 50.0, auto = false, day = "25")))
        val t = X.totals(X.entries(s, "2026-12", T), 40.0)
        assertEquals(100.0, t.late, 0.0)
        assertEquals(150.0, t.pending, 0.0)
    }

    @Test fun timesPerYearAndEnded() {
        assertEquals(12, X.timesPerYear(exp()))
        assertEquals(2, X.timesPerYear(exp(months = listOf(1, 7))))
        assertEquals(0, X.timesPerYear(exp(freq = ExpenseFreq.ONCE)))
        assertTrue(X.isEnded(exp(until = "2026-11"), "2026-12"))
        assertFalse(X.isEnded(exp(until = "2026-12"), "2026-12"))
        assertFalse(X.isEnded(exp(), "2026-12"))
    }

    @Test fun topExpensesSumTheirMonths() {
        val s = snap(listOf(exp(id = "a", name = "A", amount = 10.0, currency = Currency.USD), exp(id = "b", name = "B", amount = 300.0)))
        val top = X.topExpenses(X.entriesBetween(s, "2026-11", "2026-12", T), 40.0)
        assertEquals(listOf("A" to 800.0, "B" to 600.0), top.map { it.expense.name to it.value })
    }
}
