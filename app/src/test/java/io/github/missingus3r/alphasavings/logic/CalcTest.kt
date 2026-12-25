package io.github.missingus3r.alphasavings.logic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.missingus3r.alphasavings.data.Account
import io.github.missingus3r.alphasavings.data.Currency
import io.github.missingus3r.alphasavings.data.Goal
import io.github.missingus3r.alphasavings.data.Holding
import io.github.missingus3r.alphasavings.data.StockQuote
import io.github.missingus3r.alphasavings.data.Movement
import io.github.missingus3r.alphasavings.data.Settings
import io.github.missingus3r.alphasavings.data.Snapshot
import java.time.LocalDate

class CalcTest {
    private fun acc(id: String, cur: Currency) = Account(id, "B", "1", cur, 0, 0)
    private fun mov(id: String, acc: String, amount: Double, at: Long, deleted: Boolean = false) =
        Movement(id, acc, amount, if (amount >= 0) Movement.Kind.IN else Movement.Kind.OUT, at, "", at, deleted)
    private fun goal(target: Double, cur: Currency, deadline: String, accountId: String? = null) =
        Goal("g", "Meta", target, cur, deadline, accountId, 0, 0)

    @Test fun stocksValueComesFromHoldingsNotMovements() {
        val a = Account("s", "Corredor", "", Currency.USD, 0, 0, kind = Account.Kind.STOCKS,
            holdings = listOf(Holding("Farmashop", 1000.0, 1100.0), Holding("Apple", 500.0, 450.0)))
        val ms = listOf(mov("m1", "s", 9999.0, 1))   // los movimientos no cuentan en acciones
        val y = Calc.yieldOf(a, ms, LocalDate.of(2026, 12, 10))
        assertEquals(1500.0, y.capital, 1e-9)
        assertEquals(50.0, y.earned, 1e-9)
        assertEquals(1550.0, Calc.value(a, ms, LocalDate.of(2026, 12, 10)), 1e-9)
    }

    @Test fun liveHoldingsUsesSharesTimesPriceInAccountCurrency() {
        val a = Account("s", "Corredor", "", Currency.UYU, 0, 0, kind = Account.Kind.STOCKS, holdings = listOf(
            Holding("Apple", 8000.0, 8000.0, "AAPL", 2.0), Holding("Farmashop", 5000.0, 5100.0)))
        assertNull(Calc.liveHoldings(a, mapOf("AAPL" to StockQuote(100.0, null, "USD")), 40.0))   // 2 × 100 USD × 40 = 8000: no cambia...
        val out2 = Calc.liveHoldings(a, mapOf("AAPL" to StockQuote(110.0, null, "USD")), 40.0)!!
        assertEquals(8800.0, out2[0].value, 1e-9)     // ...a 110 sí
        assertEquals(5100.0, out2[1].value, 1e-9)     // sin símbolo queda a mano
    }

    @Test fun liveHoldingsReturnsNullWhenNothingMoves() {
        val a = Account("s", "Corredor", "", Currency.USD, 0, 0, kind = Account.Kind.STOCKS,
            holdings = listOf(Holding("Nvidia", 300.0, 400.0, "NVDA", 2.0)))
        assertNull(Calc.liveHoldings(a, mapOf("NVDA" to StockQuote(200.0, null, "USD")), 40.0))
        assertNull(Calc.liveHoldings(a, emptyMap(), 40.0))
    }

    @Test fun dayChangeSumsLiveHoldingsAgainstPreviousClose() {
        val a = Account("s", "Corredor", "", Currency.USD, 0, 0, kind = Account.Kind.STOCKS, holdings = listOf(
            Holding("Apple", 300.0, 220.0, "AAPL", 2.0), Holding("Farmashop", 100.0, 100.0)))
        val d = Calc.dayChange(listOf(a), mapOf("AAPL" to StockQuote(110.0, 100.0, "USD")), 40.0)!!
        assertEquals(800.0, d.uyu, 1e-9)        // 2 × (110 − 100) USD × 40
        assertEquals(10.0, d.pct, 1e-9)         // sobre 2 × 100 × 40
        assertNull(Calc.dayChange(listOf(a), mapOf("AAPL" to StockQuote(110.0, null, "USD")), 40.0))
    }

    @Test fun totalDayChangeCountsTodaysMovesAndStockMoves() {
        val today = LocalDate.of(2026, 12, 11)
        val z = java.time.ZoneId.systemDefault()
        val yest = today.minusDays(1).atTime(12, 0).atZone(z).toInstant().toEpochMilli()
        val now = today.atTime(9, 0).atZone(z).toInstant().toEpochMilli()
        val caja = Account("c", "B", "1", Currency.UYU, 0, 0)
        val acc = Account("s", "Corredor", "", Currency.USD, 0, 0, kind = Account.Kind.STOCKS,
            holdings = listOf(Holding("VOO", 600.0, 660.0, "VOO", 1.0)))
        val ms = listOf(mov("m1", "c", 1000.0, yest), mov("m2", "c", 200.0, now))
        val snap = Snapshot(accounts = listOf(caja, acc), movements = ms)
        // Ayer: caja 1000 + VOO 1 × 600 (cierre anterior) × 40 = 25.000. Hoy: 1200 + 660 × 40 = 27.600.
        val d = Calc.totalDayChange(snap, mapOf("VOO" to StockQuote(660.0, 600.0, "USD")), 40.0, today)!!
        assertEquals(2600.0, d.uyu, 1e-6)
        assertEquals(10.4, d.pct, 1e-6)
    }

    @Test fun stocksWithoutHoldingsAreZero() {
        val a = Account("s", "Corredor", "", Currency.USD, 0, 0, kind = Account.Kind.STOCKS)
        assertEquals(0.0, Calc.value(a, emptyList(), LocalDate.of(2026, 12, 10)), 1e-9)
    }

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

    // ---- Reparto del saldo entre metas (Ajustes → "Reparto entre metas")
    private fun split(mode: String, vararg gs: Goal) = Snapshot(
        accounts = listOf(Account("a", "B", "1", Currency.UYU, 0, 0)),
        movements = listOf(Movement("1", "a", 1000.0, Movement.Kind.IN, 1, updatedAt = 1)),
        goals = gs.toList(),
        settings = listOf(Settings(goalSplit = mode)),
    )
    private fun g(id: String, target: Double, order: Int, percent: Double? = null) =
        Goal(id, id, target, Currency.UYU, "2030-01-01", null, 0, 0, order = order, percent = percent)

    @Test fun withoutSplitEveryGoalSeesTheWholeBalance() {
        val s = split(Calc.SPLIT_NONE, g("a", 600.0, 1), g("b", 300.0, 2))
        val t = LocalDate.parse("2026-12-24")
        assertEquals(1000.0, Calc.goal(s.goals[0], s, 40.0, t).saved, 1e-6)
        assertEquals(1000.0, Calc.goal(s.goals[1], s, 40.0, t).saved, 1e-6)
    }

    @Test fun sequentialFillsByPriorityAndPassesTheRest() {
        val s = split(Calc.SPLIT_SEQUENTIAL, g("a", 600.0, 1), g("b", 300.0, 2), g("c", 500.0, 3))
        val t = LocalDate.parse("2026-12-24")
        val a = Calc.goal(s.goals[0], s, 40.0, t); val b = Calc.goal(s.goals[1], s, 40.0, t); val c = Calc.goal(s.goals[2], s, 40.0, t)
        assertEquals(600.0, a.saved, 1e-6); assertTrue(a.reached); assertFalse(a.filling)
        assertEquals(300.0, b.saved, 1e-6); assertTrue(b.reached)
        assertEquals(100.0, c.saved, 1e-6); assertTrue(c.filling)     // lo que sobra: 1000 - 600 - 300
        assertFalse(c.reached)
    }

    @Test fun sequentialRespectsTheEmergencyFund() {
        val s = split(Calc.SPLIT_SEQUENTIAL, g("a", 2000.0, 1), g("b", 300.0, 2))
        val t = LocalDate.parse("2026-12-24")
        // 20 % de fondo: quedan 800 disponibles y todos van a la #1, que todavía no llega.
        assertEquals(800.0, Calc.goal(s.goals[0], s, 40.0, t, 20.0).saved, 1e-6)
        assertEquals(0.0, Calc.goal(s.goals[1], s, 40.0, t, 20.0).saved, 1e-6)
    }

    @Test fun percentSplitsByEachGoalsShare() {
        val s = split(Calc.SPLIT_PERCENT, g("a", 5000.0, 1, 60.0), g("b", 5000.0, 2, 40.0))
        val t = LocalDate.parse("2026-12-24")
        val a = Calc.goal(s.goals[0], s, 40.0, t).saved; val b = Calc.goal(s.goals[1], s, 40.0, t).saved
        // Es el reparto inteligente de siempre (cuota del mes por prioridad y el resto según el %): todo
        // el saldo queda repartido y la de mayor % recibe más.
        assertEquals(1000.0, a + b, 1e-6)
        assertTrue(a > b)
    }

    @Test fun percentGoalsWithoutShareSplitTheRest() {
        val w = Calc.weights(listOf(g("a", 1.0, 1, 50.0), g("b", 1.0, 2), g("c", 1.0, 3)))
        assertEquals(listOf(50.0, 25.0, 25.0), w)
        assertEquals(listOf(1.0, 1.0), Calc.weights(listOf(g("a", 1.0, 1, 0.0), g("b", 1.0, 2, 0.0))))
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

    // ---- Vencimientos, transferencias y bancos (los mismos casos que calc.test.ts del escritorio).

    private val jan2026 = java.time.LocalDate.parse("2026-01-01").atStartOfDay(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val autoGoal = Goal("g", "Auto", 12000.0, Currency.UYU, "2027-01-01", null, 0, 0, order = 1, percent = 100.0)
    private fun bankAcc(id: String, bank: String = "B", cur: Currency = Currency.UYU, kind: Account.Kind = Account.Kind.SAVINGS, createdAt: Long = 0) =
        Account(id, bank, "", cur, createdAt, 0, kind = kind)
    private fun inMov(id: String, acc: String, amount: Double, at: Long, transferId: String? = null) =
        Movement(id, acc, amount, if (amount >= 0) Movement.Kind.IN else Movement.Kind.OUT, at, "", at, transferId = transferId)

    @Test fun transferDoesNotChangeTheSplit() {
        val accounts = listOf(bankAcc("a1"), bankAcc("a2"))
        val today = LocalDate.of(2026, 12, 8)
        val base = listOf(inMov("1", "a1", 1000.0, jan2026))
        val r0 = Calc.allocate(Snapshot(accounts, base, listOf(autoGoal)), 40.0, 20.0, 50.0, today)
        val moved = base + inMov("2", "a1", -400.0, jan2026 + 5, "t") + inMov("3", "a2", 400.0, jan2026 + 5, "t")
        val r1 = Calc.allocate(Snapshot(accounts, moved, listOf(autoGoal)), 40.0, 20.0, 50.0, today)
        assertEquals(r0.fund, r1.fund, 1e-6)
        assertEquals(r0.goals["g"]!!, r1.goals["g"]!!, 1e-6)
    }

    @Test fun orphanTransferIsIgnoredWithoutBreaking() {
        val snap = Snapshot(listOf(bankAcc("a1")), listOf(inMov("1", "a1", 1000.0, jan2026), inMov("2", "a1", -400.0, jan2026 + 5, "t")), listOf(autoGoal))
        val today = LocalDate.of(2026, 12, 8)
        val r = Calc.allocate(snap, 40.0, 20.0, 50.0, today)
        assertEquals(Calc.total(snap, Currency.UYU, 40.0, today), r.fund + r.goals["g"]!!, 1e-6)
    }

    @Test fun closedAccountDoesNotYield() {
        val t = term(10.0, "2026-01-01", "2026-12-31").copy(closedAt = 5)
        val y = Calc.yieldOf(t, listOf(mov("1", "t", 100_000.0, 1)), LocalDate.of(2026, 7, 1))
        assertEquals(0.0, y.earned, 0.0)
        assertNull(y.atMaturity)
        assertNull(y.daysToEnd)
        assertTrue(Calc.isClosed(t))
        assertTrue(!Calc.isClosed(bankAcc("x")))
    }

    @Test fun lastChangeCountsTransfers() {
        val ms = listOf(inMov("1", "a1", 500.0, 1), inMov("2", "a1", -100.0, 2, "t"))
        assertEquals("2", Calc.lastChange("a1", ms)!!.movement.id)
    }

    @Test fun expiredTermsOnlyLiveOpenDueAndWithMoney() {
        val today = LocalDate.of(2026, 12, 8)
        fun t(id: String, end: String? = "2026-12-08", closedAt: Long? = null, deleted: Boolean = false) =
            Account(id, "B", "", Currency.UYU, 0, 0, deleted = deleted, kind = Account.Kind.TERM, rate = 5.0, startDate = "2026-06-01", endDate = end, closedAt = closedAt)
        val accounts = listOf(t("hoy"), t("sinFecha", end = null), t("vacio"), t("cerrado", closedAt = 1), t("borrado", deleted = true), t("manana", end = "2026-12-09"), bankAcc("caja"))
        val ms = accounts.filter { it.id != "vacio" }.map { inMov("m-${it.id}", it.id, 1000.0, 1) }
        assertEquals(listOf("hoy"), Calc.expiredTerms(Snapshot(accounts, ms), today).map { it.id })
    }

    @Test fun banksGroupIgnoringCaseAndSpacesInOrder() {
        assertEquals(Calc.bankKey("brou"), Calc.bankKey("  BROU "))
        assertEquals("banco itaú", Calc.bankKey("Banco   Itaú"))
        val gs = Calc.groupByBank(listOf(bankAcc("1", "BROU"), bankAcc("2", "Itaú"), bankAcc("3", "brou ")))
        assertEquals(listOf("BROU", "Itaú"), gs.map { it.bank })
        assertEquals(listOf("1", "3"), gs[0].accounts.map { it.id })
    }

    @Test fun extendStartsAtMaturityWithSameLength() {
        val t = term(10.0, "2026-01-01", "2026-07-01")
        val p = Calc.extendPlan(t, listOf(mov("1", "t", 100_000.0, 1)), LocalDate.of(2026, 12, 8))
        assertEquals(LocalDate.of(2026, 7, 1), p.start)
        assertEquals(181L, p.days)
        assertEquals(LocalDate.of(2026, 12, 29), p.end)
        assertEquals(100_000 * 0.1 * 181 / 365, p.interest, 1e-6)
    }

    @Test fun closeTargetsSameBankAndCurrencyFirst() {
        val t = bankAcc("t", "Itaú", Currency.USD, Account.Kind.TERM)
        val cajaUyuItau = bankAcc("c1", "Itaú", Currency.UYU, createdAt = 1)
        val cajaUsdBrou = bankAcc("c2", "BROU", Currency.USD, createdAt = 2)
        val s1 = Snapshot(listOf(t, cajaUyuItau, cajaUsdBrou))
        val r1 = Calc.closeTargets(s1, t)
        assertNull(r1.preferred)
        assertEquals(listOf("c2"), r1.options.map { it.id })
        val cajaUsdItau = bankAcc("c3", " itaú", Currency.USD, createdAt = 3)
        val closed = bankAcc("x", "Itaú", Currency.USD, createdAt = 4).copy(closedAt = 1)
        val r2 = Calc.closeTargets(s1.copy(accounts = s1.accounts + cajaUsdItau + closed), t)
        assertEquals("c3", r2.preferred?.id)
        assertEquals(listOf("c2", "c3"), r2.options.map { it.id })
    }

    @Test fun closeTargetsOnlySavings() {
        val t = bankAcc("t", "Itaú", kind = Account.Kind.TERM)
        val otroPf = bankAcc("p", "Itaú", kind = Account.Kind.TERM, createdAt = 1)
        val inv = bankAcc("i", "Itaú", kind = Account.Kind.INVEST, createdAt = 2)
        val caja = bankAcc("c", "BROU", createdAt = 3)
        assertEquals(listOf("c"), Calc.closeTargets(Snapshot(listOf(t, otroPf, inv, caja)), t).options.map { it.id })
    }

    @Test fun canResolveOnlyIfStillDueAsShown() {
        val t = term(10.0, "2026-01-01", "2026-07-01")
        val ms = listOf(mov("1", "t", 100_000.0, 1))
        val today = LocalDate.of(2026, 12, 8)
        fun snap(a: Account, m: List<Movement> = ms) = Snapshot(listOf(a), m)
        assertTrue(Calc.canResolve(snap(t), "t", "2026-07-01", today))
        assertFalse(Calc.canResolve(snap(t.copy(closedAt = 5)), "t", "2026-07-01", today))
        assertFalse(Calc.canResolve(snap(t.copy(startDate = "2026-07-01", endDate = "2027-01-01")), "t", "2026-07-01", today))
        assertFalse(Calc.canResolve(snap(t, emptyList()), "t", "2026-07-01", today))
        assertFalse(Calc.canResolve(snap(t.copy(deleted = true)), "t", "2026-07-01", today))
        assertFalse(Calc.canResolve(snap(t), "otro", "2026-07-01", today))
    }

    @Test fun retargetGoalsMovesOnlyLiveGoalsOfTheTerm() {
        val goals = listOf(goal(1.0, Currency.UYU, "2027-01-01", "t").copy(id = "g1"),
            goal(1.0, Currency.UYU, "2027-01-01", "x").copy(id = "g2"),
            goal(1.0, Currency.UYU, "2027-01-01", "t").copy(id = "g3", deleted = true))
        assertEquals(listOf("g1" to "caja"), Calc.retargetGoals(goals, "t", "caja").map { it.id to it.accountId })
    }

    @Test fun reorderByBankKeepsBanksTogether() {
        assertEquals(listOf("b", "c", "a"), Calc.moveIn(listOf("a", "b", "c"), 0, 2))
        assertEquals(listOf("a", "b"), Calc.moveIn(listOf("a", "b"), 0, 5))
        val accs = listOf(bankAcc("1", "BROU"), bankAcc("2", "Itaú"), bankAcc("3", "brou "), bankAcc("4", "Itaú"))
        val chosen = listOf(listOf("4", "2"), listOf("3", "1"))
        val flat = Calc.flatOrder(chosen)
        assertEquals(listOf("4", "2", "3", "1"), flat)
        val reordered = accs.map { it.copy(order = flat.indexOf(it.id)) }
        assertEquals(chosen, Calc.groupByBank(Calc.byOrder(reordered)).map { g -> g.accounts.map { it.id } })
    }

    @Test fun extendLateProposesAnEndAfterToday() {
        val t = term(10.0, "2026-01-01", "2026-01-31")
        val p = Calc.extendPlan(t, listOf(mov("1", "t", 1000.0, 1)), LocalDate.of(2026, 4, 15))
        assertEquals(LocalDate.of(2026, 1, 31), p.start)
        assertEquals(30L, p.days)
        assertEquals(LocalDate.of(2026, 5, 1), p.end)
        assertEquals(LocalDate.of(2026, 5, 31), Calc.extendPlan(t, emptyList(), LocalDate.of(2026, 5, 1)).end)
    }

    @Test fun extendWithoutStartCountsFromCreation() {
        val t = term(10.0, "2026-01-01", "2026-07-01").copy(startDate = null, createdAt = jan2026)
        assertEquals(181L, Calc.extendPlan(t, emptyList(), LocalDate.of(2026, 12, 8)).days)
    }

    @Test fun transferAndClosedMovementsAreNotEditable() {
        val a = acc("a", Currency.UYU)
        assertTrue(Calc.canEditMovement(mov("1", "a", 1.0, 1), a))
        assertFalse(Calc.canEditMovement(mov("1", "a", 1.0, 1).copy(transferId = "x"), a))
        assertFalse(Calc.canEditMovement(mov("1", "a", 1.0, 1), a.copy(closedAt = 5)))
    }

    // ---- Inicio del ahorro (mismos casos que calc.test.ts del escritorio)

    @Test fun timeSinceCountsUpToToday() {
        val hoy = LocalDate.parse("2026-12-19")
        assertEquals("hoy", Calc.timeSince("2026-12-19", hoy))
        assertEquals("5 días", Calc.timeSince("2026-12-14", hoy))
        assertEquals("6 meses y 4 semanas", Calc.timeSince("2026-05-21", hoy))
        assertNull(Calc.timeSince("2026-12-20", hoy))
        assertNull(Calc.timeSince("", hoy))
        assertNull(Calc.timeSince(null, hoy))
        assertEquals("hace 5 días", Calc.agoLabel("2026-12-14", hoy))
    }

    @Test fun monthlyAverageNeedsAMonth() {
        val hoy = LocalDate.parse("2026-12-19")
        assertNull(Calc.monthlyAverage(1000.0, "2026-12-10", hoy))
        assertNull(Calc.monthlyAverage(1000.0, null, hoy))
        assertEquals(6000.0 / (183 / Calc.DAYS_PER_MONTH), Calc.monthlyAverage(6000.0, "2026-06-19", hoy)!!, 1e-6)
    }
}
