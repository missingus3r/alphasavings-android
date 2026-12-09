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

    @Test fun investmentCompoundsDailyWhenUnsetOrMarked() {
        for (a in listOf(term(10.0, "2025-01-01", null, Account.Kind.INVEST), term(10.0, "2025-01-01", null, Account.Kind.INVEST).copy(compound = true))) {
            val y = Calc.yieldOf(a, listOf(mov("1", "t", 1_000.0, 1)), LocalDate.of(2027, 1, 1))   // 730 días
            assertEquals(1_000.0 * (Math.pow(1 + 0.1 / 365, 730.0) - 1), y.earned, 0.01)
        }
    }

    @Test fun investmentSimpleInterest() {
        val a = term(10.0, "2025-01-01", null, Account.Kind.INVEST).copy(compound = false)
        val y = Calc.yieldOf(a, listOf(mov("1", "t", 1_000.0, 1)), LocalDate.of(2027, 1, 1))   // 730 días
        assertEquals(200.0, y.earned, 0.01)
    }

    @Test fun savingsDoesNotYieldAndGoalsCountInterest() {
        val snap = Snapshot(listOf(term(10.0, "2026-01-01", "2027-01-01")), listOf(mov("1", "t", 100_000.0, 1)))
        val g = Calc.goal(goal(200_000.0, Currency.UYU, "2027-06-07"), snap, 40.0, LocalDate.of(2027, 1, 1))
        assertEquals(110_000.0, g.saved, 0.01)
        assertEquals(0.0, Calc.yieldOf(acc("x", Currency.UYU), emptyList(), LocalDate.of(2027, 1, 1)).earned, 0.0)
    }

    @Test fun correctionIsNotTheLastChange() {
        val ms = listOf(
            Movement("1", "a", 100.0, Movement.Kind.IN, 1, updatedAt = 1),
            Movement("2", "a", 50.0, Movement.Kind.IN, 2, updatedAt = 2),
            Movement("3", "a", -20.0, Movement.Kind.SET, 3, updatedAt = 3),
        )
        val c = Calc.lastChange("a", ms)!!
        assertEquals("2", c.movement.id)
        assertEquals(130.0, Calc.balance("a", ms), 1e-9)
        assertNull(Calc.history("a", ms).first().percent)
    }

    @Test fun goalWithPercentGetsShareAfterEmergencyFund() {
        val snap = Snapshot(
            accounts = listOf(Account("a", "B", "1", Currency.UYU, 0, 0)),
            movements = listOf(Movement("1", "a", 1000.0, Movement.Kind.IN, 1, updatedAt = 1)),
            goals = listOf(Goal("g", "Viaje", 1000.0, Currency.UYU, "2030-01-01", null, 0, 0, percent = 25.0)),
        )
        val today = LocalDate.parse("2026-12-08")
        // 20 % de fondo: el ingreso completa el fondo (200) y el resto va a la única meta (800).
        assertEquals(200.0, Calc.emergency(snap, Currency.UYU, 40.0, today, 20.0), 1e-6)
        assertEquals(800.0, Calc.goal(snap.goals[0], snap, 40.0, today, 20.0).saved, 1e-6)
        assertEquals(25.0, Calc.assignedPercent(snap.goals), 1e-9)
    }

    private fun em(vararg ms: Movement) = Snapshot(
        accounts = listOf(Account("a", "B", "1", Currency.UYU, 0, 0)), movements = ms.toList())

    @Test fun emergencyWithdrawalOnlyLowersTheFund() {
        val t = LocalDate.parse("2026-12-08")
        val dep = Movement("1", "a", 1000.0, Movement.Kind.IN, 1, updatedAt = 1)
        val fromFund = Movement("2", "a", -100.0, Movement.Kind.OUT, 2, updatedAt = 2, fromEmergency = true)
        val s1 = em(dep, fromFund)
        assertEquals(100.0, Calc.emergency(s1, Currency.UYU, 40.0, t, 20.0), 1e-9)
        assertEquals(800.0, Calc.available(s1, Currency.UYU, 40.0, t, 20.0), 1e-9)
        assertEquals(80.0, Calc.emergencyMissing(s1, Currency.UYU, 40.0, t, 20.0), 1e-9)   // objetivo 20 % de 900
        // Un ingreso posterior repone el fondo primero.
        val s2 = em(dep, fromFund, Movement("3", "a", 100.0, Movement.Kind.IN, 3, updatedAt = 3))
        assertEquals(200.0, Calc.emergency(s2, Currency.UYU, 40.0, t, 20.0), 1e-9)
        assertEquals(0.0, Calc.emergencyMissing(s2, Currency.UYU, 40.0, t, 20.0), 1e-9)
    }

    @Test fun generalWithdrawalLowersEverythingProportionally() {
        val t = LocalDate.parse("2026-12-08")
        val s = em(Movement("1", "a", 1000.0, Movement.Kind.IN, 1, updatedAt = 1),
            Movement("2", "a", -100.0, Movement.Kind.OUT, 2, updatedAt = 2))
        assertEquals(180.0, Calc.emergency(s, Currency.UYU, 40.0, t, 20.0), 1e-9)
        assertEquals(720.0, Calc.available(s, Currency.UYU, 40.0, t, 20.0), 1e-9)
    }

    @Test fun goalQuotaComesBeforeRefillingTheFundAboveTheFloor() {
        val jan = java.time.LocalDate.parse("2026-01-01").atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val snap = Snapshot(
            accounts = listOf(Account("a", "B", "1", Currency.UYU, 0, 0)),
            movements = listOf(Movement("1", "a", 1000.0, Movement.Kind.IN, jan, updatedAt = 1)),
            goals = listOf(Goal("g", "Auto", 12000.0, Currency.UYU, "2027-01-01", null, 0, 0, order = 1, percent = 100.0)),
        )
        // Objetivo del fondo 200, piso 100: el ingreso pone 100 en el fondo y el resto en la cuota de la meta (~1.000/mes).
        val a = Calc.allocate(snap, 40.0, 20.0, 50.0)
        assertEquals(100.0, a.fund, 1e-6)
        assertEquals(900.0, a.goals["g"]!!, 1e-6)
        assertEquals(Calc.Split(900.0, 100.0), a.splits["1"])
    }

    @Test fun withTodayEverythingIsSplitBetweenFundAndGoals() {
        val jan = java.time.LocalDate.parse("2026-01-01").atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
        val g = Goal("g", "Auto", 12000.0, Currency.UYU, "2027-01-01", null, 0, 0, order = 1, percent = 100.0)
        // Una corrección hacia arriba (no es ingreso) hace de interés: antes quedaba sin repartir.
        val snap = Snapshot(
            accounts = listOf(Account("a", "B", "1", Currency.UYU, 0, 0)),
            movements = listOf(Movement("1", "a", 1000.0, Movement.Kind.IN, jan, updatedAt = 1), Movement("2", "a", 500.0, Movement.Kind.SET, jan + 1, updatedAt = 2)),
            goals = listOf(g),
        )
        val today = LocalDate.of(2026, 12, 8)
        val a = Calc.allocate(snap, 40.0, 20.0, 50.0, today)
        assertEquals(Calc.total(snap, Currency.UYU, 40.0, today), a.fund + a.goals["g"]!!, 1e-6)
        assertEquals(300.0, a.fund, 1e-6)   // el fondo llega a su 20 % del total (1.500)
        assertEquals(1200.0, Calc.goal(g, snap, 40.0, today, 20.0).saved, 1e-6)
    }
}
