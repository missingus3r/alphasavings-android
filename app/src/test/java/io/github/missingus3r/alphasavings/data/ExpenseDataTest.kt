package io.github.missingus3r.alphasavings.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import org.bson.Document
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import io.github.missingus3r.alphasavings.logic.Expenses
import io.github.missingus3r.alphasavings.logic.Merge
import java.io.File

/** Gastos y notas de metas: lo que viaja a Mongo tiene que quedar igual que lo del escritorio. */
class ExpenseDataTest {
    // El mismo Json que usa Sync.
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    /** Lo que hace Sync al leer un documento de Mongo. */
    private fun <T> read(ser: kotlinx.serialization.KSerializer<T>, d: Document): T {
        d.remove("_id")
        return json.decodeFromJsonElement(ser, Bson.toJson(d))
    }

    /** Lo que hace Sync al escribir uno de los modelos de gastos. */
    private fun <T> write(ser: kotlinx.serialization.KSerializer<T>, x: T): Document =
        Bson.toDocument(json.encodeToJsonElement(ser, x).jsonObject)

    @Test fun desktopExpenseReadsWithDefaultsAndKeepsUnknownFields() {
        // Como lo escribe Node/Rust: un entero que llegó como Double, meses Int64 y un campo que el teléfono no conoce.
        val d = Document(mapOf("_id" to "e", "id" to "e", "name" to "Spotify", "amount" to 15, "currency" to "USD",
            "months" to listOf(1L, 7L), "prices" to listOf(Document(mapOf("from" to "2026-12", "amount" to 15.0))),
            "updatedAt" to 1796694608213.0, "futuro" to "x", "freq" to "EVENTUAL"))
        val ser = Bson.keepExtra(Expense.serializer())
        val e = read(ser, d)
        assertEquals(ExpenseFreq.EVENTUAL, e.freq)
        assertEquals(15.0, e.amount, 0.0)
        assertEquals(listOf(1, 7), e.months)
        assertNull(e.until)
        assertEquals(Currency.UYU, e.prices[0].currency)
        assertEquals(1796694608213L, e.updatedAt)
        assertEquals(JsonPrimitive("x"), e.extra["futuro"])

        val back = write(ser, e.copy(updatedAt = 1796694700000L))
        assertEquals("x", back["futuro"])
        assertFalse(back.containsKey("extra"))
        // Montos Double, tiempos y meses Int64, como el escritorio.
        assertTrue(back["amount"] is Double)
        assertTrue(back["updatedAt"] is Long)
        assertTrue(back["createdAt"] is Long)
        assertEquals(listOf(1L, 7L), back["months"])
        assertTrue((back["prices"] as List<*>).all { (it as Document)["amount"] is Double })
        assertTrue(back.containsKey("until") && back["until"] == null)
    }

    @Test fun aDocumentWithAnUnknownFreqIsUnreadableNotGuessed() {
        val d = Document(mapOf("_id" to "e", "id" to "e", "freq" to "WEEKLY"))
        assertTrue(runCatching { read(Bson.keepExtra(Expense.serializer()), d) }.isFailure)
    }

    @Test fun paymentAndListsDefaults() {
        val p = read(Bson.keepExtra(Payment.serializer()), Document(mapOf("_id" to "e:2026-12", "id" to "e:2026-12", "expenseId" to "e", "month" to "2026-12", "amount" to 15.5)))
        assertEquals(PaymentStatus.PAID, p.status)
        assertEquals(15.5, p.amount, 0.0)
        val l = read(Bson.keepExtra(ExpenseLists.serializer()), Document(mapOf("categories" to listOf("IA"), "paidWith" to listOf("PayPal"))))
        assertEquals("listas", l.id)
        assertEquals(listOf("PayPal"), l.paidWith)
        val back = write(Bson.keepExtra(Payment.serializer()), p.copy(at = 5))
        assertEquals(5L, back["at"])
        assertEquals("PAID", back["status"])
    }

    @Test fun goalNoteIsWrittenOnlyWhenThere() {
        val g = Goal("g", "Viaje", 100.0, Currency.USD, "2027-06-30", null, 0, 1)
        assertFalse(Document.parse(json.encodeToString(Goal.serializer(), g)).containsKey("note"))
        assertEquals("con hotel", Document.parse(json.encodeToString(Goal.serializer(), g.copy(note = "con hotel")))["note"])
        // Una meta con notas escritas en la PC se lee con sus notas.
        val read = json.decodeFromJsonElement(Goal.serializer(), Bson.toJson(Document(mapOf("id" to "g", "name" to "V", "target" to 1.0,
            "currency" to "UYU", "deadline" to "2027-01-01", "createdAt" to 0, "updatedAt" to 1, "note" to "seña pagada"))))
        assertEquals("seña pagada", read.note)
    }

    @Test fun oldLocalFileWithoutExpensesStillLoads() {
        val s = json.decodeFromString(Snapshot.serializer(), """{"accounts":[]}""")
        assertTrue(s.expenses.isEmpty() && s.payments.isEmpty() && s.expenseLists.isEmpty())
    }

    @Test fun mergeIncludesTheExpenseCollections() {
        val local = Snapshot(expenses = listOf(Expense("a", name = "local", updatedAt = 5)), payments = listOf(Payment("p", updatedAt = 1)))
        val remote = Snapshot(expenses = listOf(Expense("a", name = "remoto", updatedAt = 2), Expense("b", updatedAt = 1)),
            expenseLists = listOf(ExpenseLists(updatedAt = 3)))
        val m = Merge.snapshots(local, remote)
        assertEquals("local", m.expenses.first { it.id == "a" }.name)
        assertEquals(setOf("a", "b"), m.expenses.map { it.id }.toSet())
        assertEquals(1, m.expenseLists.size)
        assertEquals(listOf("a"), Merge.toPush(m.expenses, remote.expenses).map { it.id })
        assertEquals(listOf("p"), Merge.toPush(m.payments, remote.payments).map { it.id })
    }

    private fun store(): Store = Store(File.createTempFile("ahorros", ".json").apply { deleteOnExit(); writeText("{}") })

    private fun form(amount: Double = 100.0, category: String = "IA", paidWith: String = "PayPal") = ExpenseForm(
        name = "Claude", category = category, amount = amount, currency = Currency.USD, approx = false, auto = true,
        paidWith = paidWith, day = "10", freq = ExpenseFreq.MONTHLY, months = emptyList(), from = "2026-01", until = null, note = "",
    )

    @Test fun savingANewAmountKeepsThePastPrices() {
        val st = store()
        val id = st.saveExpense(null, form(), "2026-12")
        assertEquals(listOf(PricePoint("2026-01", 100.0, Currency.USD)), st.snap.value.expenses.single().prices)
        st.saveExpense(id, form(amount = 120.0), "2026-09")
        val e = st.snap.value.expenses.single()
        assertEquals(120.0, e.amount, 0.0)
        assertEquals(listOf(PricePoint("2026-01", 100.0, Currency.USD), PricePoint("2026-09", 120.0, Currency.USD)), e.prices)
        // Sin cambiar el monto, el historial queda igual.
        st.saveExpense(id, form(amount = 120.0).copy(name = "Claude Max"), "2026-12")
        assertEquals(2, st.snap.value.expenses.single().prices.size)
    }

    @Test fun deletingAnExpenseDeletesItsPayments() {
        val st = store()
        val id = st.saveExpense(null, form(), "2026-12")
        st.setPayment(id, "2026-12", PaymentStatus.PAID, 99.0, Currency.USD, " ok ")
        assertEquals("ok", st.snap.value.payments.single().note)
        assertEquals("$id:2026-12", st.snap.value.payments.single().id)
        st.deleteExpense(id)
        assertTrue(st.snap.value.expenses.single().deleted)
        assertTrue(st.snap.value.payments.single().deleted)
    }

    @Test fun removingAnItemInUseClearsItsExpensesAtOnce() {
        val st = store()
        st.saveExpense(null, form(), "2026-12")
        st.saveExpense(null, form(category = "Servicios", paidWith = "paypal"), "2026-12")
        st.addListItem(Expenses.ListKind.PAID_WITH, "Tarjeta OCA")
        assertEquals(listOf("PayPal", "Tarjeta OCA"), Expenses.listsOf(st.snap.value).paidWith)
        st.removeListItem(Expenses.ListKind.PAID_WITH, "PAYPAL")
        val s = st.snap.value
        assertTrue(s.expenses.all { it.paidWith == "" })
        assertEquals(listOf("Tarjeta OCA"), Expenses.listsOf(s).paidWith)
        // Los tipos guardados siguen como se veían (los de fábrica + lo usado).
        assertTrue("IA" in s.expenseLists.single().categories)
    }

    @Test fun editingAGoalKeepsItsNote() {
        val st = store()
        st.saveGoal(null, "Viaje", 100.0, Currency.USD, "2027-06-30", null, 1, null, "con hotel")
        val g = st.snap.value.goals.single()
        assertEquals("con hotel", g.note)
        st.saveGoal(g.id, "Viaje 2", 200.0, Currency.USD, "2027-06-30", null, 1, null)
        assertEquals("con hotel", st.snap.value.goals.single().note)
        st.saveGoal(g.id, "Viaje 2", 200.0, Currency.USD, "2027-06-30", null, 1, null, "  ")
        assertEquals("", st.snap.value.goals.single().note)
    }
}
