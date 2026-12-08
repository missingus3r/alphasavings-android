package io.github.missingus3r.alphasavings.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.missingus3r.alphasavings.data.Account
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Goal
import io.github.missingus3r.alphasavings.data.Movement
import io.github.missingus3r.alphasavings.data.Snapshot
import java.time.LocalDate

class CalcTest {
    private fun acc(id: String, cur: Currency) = Account(id, "B", "1", cur, 0, 0)
    private fun mov(id: String, acc: String, amount: Double, at: Long, deleted: Boolean = false) =
        Movement(id, acc, amount, if (amount >= 0) Movement.Kind.IN else Movement.Kind.OUT, at, "", at, deleted)
    private fun goal(target: Double, cur: Currency, deadline: String, accountId: String? = null) =
        Goal("g", "Meta", target, cur, deadline, accountId, 0, 0)

    @Test fun balanceIgnoresDeleted() {
        val ms = listOf(mov("1", "a", 1000.0, 1), mov("2", "a", -200.0, 2), mov("3", "a", 50.0, 3, deleted = true), mov("4", "b", 9.0, 4))
        assertEquals(800.0, Calc.balance("a", ms), 0.001)
    }

    @Test fun lastChangeIsPercentOfBalanceBefore() {
        val ms = listOf(mov("1", "a", 10_000.0, 1), mov("2", "a", 1_000.0, 2))
        val c = Calc.lastChange("a", ms)!!
        assertEquals(1_000.0, c.movement.amount, 0.001)
        assertEquals(10.0, c.percent!!, 0.001)
    }

    @Test fun lastChangeWithdrawalIsNegative() {
        val ms = listOf(mov("1", "a", 2_000.0, 1), mov("2", "a", -500.0, 2))
        assertEquals(-25.0, Calc.lastChange("a", ms)!!.percent!!, 0.001)
    }

    @Test fun firstMovementHasNoPercent() {
        assertNull(Calc.lastChange("a", listOf(mov("1", "a", 500.0, 1)))!!.percent)
    }

    @Test fun convertBothWays() {
        assertEquals(4_000.0, Calc.convert(100.0, Currency.USD, Currency.UYU, 40.0), 0.001)
        assertEquals(100.0, Calc.convert(4_000.0, Currency.UYU, Currency.USD, 40.0), 0.001)
        assertEquals(7.0, Calc.convert(7.0, Currency.UYU, Currency.UYU, 40.0), 0.001)
    }

    @Test fun goalSumsAllAccountsInGoalCurrency() {
        val snap = Snapshot(
            accounts = listOf(acc("p", Currency.UYU), acc("d", Currency.USD)),
            movements = listOf(mov("1", "p", 40_000.0, 1), mov("2", "d", 500.0, 2)),
        )
        val g = Calc.goal(goal(2_000.0, Currency.USD, "2027-06-07"), snap, 40.0, LocalDate.of(2026, 12, 7))
        assertEquals(1_500.0, g.saved, 0.001)           // 1000 de los pesos + 500
        assertEquals(500.0, g.remaining, 0.001)
        assertEquals(0.75, g.progress, 0.001)
        assertEquals(182, g.daysLeft)
        // 182 días ≈ 5,98 meses → ~83,6 por mes; 26 semanas → ~19,2 por semana
        assertEquals(500.0 / (182 / Calc.DAYS_PER_MONTH), g.perMonth, 0.01)
        assertEquals(500.0 / 26.0, g.perWeek, 0.01)
    }

    @Test fun goalOnlyOneAccount() {
        val snap = Snapshot(
            accounts = listOf(acc("p", Currency.UYU), acc("d", Currency.USD)),
            movements = listOf(mov("1", "p", 40_000.0, 1), mov("2", "d", 500.0, 2)),
        )
        val g = Calc.goal(goal(2_000.0, Currency.USD, "2027-06-07", accountId = "d"), snap, 40.0, LocalDate.of(2026, 12, 7))
        assertEquals(500.0, g.saved, 0.001)
    }

    @Test fun lessThanAMonthLeftMeansAllNow() {
        val g = Calc.goal(goal(1_000.0, Currency.UYU, "2026-12-20"), Snapshot(), 40.0, LocalDate.of(2026, 12, 7))
        assertEquals(1_000.0, g.perMonth, 0.001)
        assertEquals(13, g.daysLeft)
    }

    @Test fun reachedGoalNeedsNothing() {
        val snap = Snapshot(listOf(acc("p", Currency.UYU)), listOf(mov("1", "p", 5_000.0, 1)))
        val g = Calc.goal(goal(1_000.0, Currency.UYU, "2027-12-07"), snap, 40.0, LocalDate.of(2026, 12, 7))
        assertEquals(0.0, g.remaining, 0.001)
        assertEquals(0.0, g.perMonth, 0.001)
        assertEquals(1.0, g.progress, 0.001)
        assertTrue(g.reached)
    }

    @Test fun overdueGoal() {
        val g = Calc.goal(goal(1_000.0, Currency.UYU, "2026-11-01"), Snapshot(), 40.0, LocalDate.of(2026, 12, 7))
        assertTrue(g.overdue)
        assertEquals(1_000.0, g.perMonth, 0.001)
    }

    @Test fun parseAmounts() {
        assertEquals(1234.5, Calc.parseAmount("1.234,5")!!, 0.001)
        assertEquals(1234.5, Calc.parseAmount("1,234.5")!!, 0.001)
        assertEquals(1234.5, Calc.parseAmount("1234,5")!!, 0.001)
        assertEquals(1234.5, Calc.parseAmount("1234.5")!!, 0.001)
        assertEquals(1234.0, Calc.parseAmount("1.234")!!, 0.001)
        assertEquals(1234567.0, Calc.parseAmount("1.234.567")!!, 0.001)
        assertEquals(12.34, Calc.parseAmount("12.34")!!, 0.001)
        assertEquals(500.0, Calc.parseAmount(" $ 500 ")!!, 0.001)
        assertNull(Calc.parseAmount("abc"))
        assertNull(Calc.parseAmount(""))
    }

    @Test fun formatsInUruguayanStyle() {
        assertEquals("$ 1.234,50", Calc.money(1234.5, Currency.UYU))
        assertEquals("US$ 1.000", Calc.money(1000.0, Currency.USD))
        assertEquals("-$ 20", Calc.money(-20.0, Currency.UYU))
        assertEquals("+10,0 %", Calc.percent(10.0))
        assertEquals("-2,5 %", Calc.percent(-2.5))
    }

    private fun term(rate: Double, start: String, end: String?, kind: Account.Kind = Account.Kind.TERM) =
        Account("t", "B", "1", Currency.UYU, 0, 0, kind = kind, rate = rate, startDate = start, endDate = end)

    @Test fun termDepositSimpleInterestUntilToday() {
        val a = term(10.0, "2026-01-01", "2027-01-01")   // 365 días al 10 %
        val ms = listOf(mov("1", "t", 100_000.0, 1))
        val y = Calc.yieldOf(a, ms, LocalDate.of(2026, 7, 2))   // 182 días
        assertEquals(100_000.0 * 0.10 * 182 / 365, y.earned, 0.01)
        assertEquals(10_000.0, y.atMaturity!!, 0.01)
        assertEquals(183L, y.daysToEnd)
    }

    @Test fun termDepositStopsAtMaturity() {
        val a = term(10.0, "2026-01-01", "2027-01-01")
        val y = Calc.yieldOf(a, listOf(mov("1", "t", 100_000.0, 1)), LocalDate.of(2028, 1, 1))
        assertEquals(10_000.0, y.earned, 0.01)
        assertEquals(110_000.0, y.value, 0.01)
    }

    @Test fun investmentCompounds() {
        val a = term(10.0, "2025-01-01", null, Account.Kind.INVEST)
        val y = Calc.yieldOf(a, listOf(mov("1", "t", 1_000.0, 1)), LocalDate.of(2027, 1, 1))   // 730 días
        assertEquals(1_000.0 * (Math.pow(1.1, 730 / 365.0) - 1), y.earned, 0.01)
    }

    @Test fun savingsDoesNotYieldAndGoalsCountInterest() {
        val snap = Snapshot(listOf(term(10.0, "2026-01-01", "2027-01-01")), listOf(mov("1", "t", 100_000.0, 1)))
        val g = Calc.goal(goal(200_000.0, Currency.UYU, "2027-06-07"), snap, 40.0, LocalDate.of(2027, 1, 1))
        assertEquals(110_000.0, g.saved, 0.01)
        assertEquals(0.0, Calc.yieldOf(acc("x", Currency.UYU), emptyList(), LocalDate.of(2027, 1, 1)).earned, 0.0)
    }
}
