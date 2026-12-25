package io.github.missingus3r.alphasavings.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import io.github.missingus3r.alphasavings.logic.Calc
import io.github.missingus3r.alphasavings.logic.Expenses
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Copia local de todo (un JSON en el teléfono). La app lee y escribe siempre acá, con o sin
 * internet; [Sync] la empareja con Mongo después.
 */
class Store(private val file: File) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val _snap = MutableStateFlow(load())
    val snap: StateFlow<Snapshot> = _snap.asStateFlow()

    /** Avisa que hubo un cambio local (la app lo usa para sincronizar enseguida). */
    var onLocalChange: () -> Unit = {}

    private fun load(): Snapshot =
        runCatching { json.decodeFromString<Snapshot>(file.readText()) }.getOrDefault(Snapshot())

    @Synchronized
    fun replace(s: Snapshot) {
        _snap.value = s
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(s))
        tmp.renameTo(file).takeIf { it } ?: run { file.writeText(tmp.readText()); tmp.delete() }
    }

    private fun edit(f: (Snapshot) -> Snapshot) {
        synchronized(this) { replace(f(_snap.value)) }
        onLocalChange()
    }

    private fun now() = System.currentTimeMillis()
    private fun newId() = UUID.randomUUID().toString()

    private inline fun <T : Synced> List<T>.upsert(item: T): List<T> =
        if (any { it.id == item.id }) map { if (it.id == item.id) item else it } else this + item

    fun saveAccount(
        id: String?, bank: String, number: String, currency: Currency,
        kind: Account.Kind = Account.Kind.SAVINGS, rate: Double = 0.0, startDate: String? = null, endDate: String? = null,
        compound: Boolean? = null, holdings: List<Holding>? = null,
    ) = edit { s ->
        val old = s.accounts.find { it.id == id }
        // Las acciones solo se guardan en cuentas de tipo Acciones; null = dejar las que había.
        val hold = if (kind == Account.Kind.STOCKS) (holdings ?: old?.holdings ?: emptyList()) else emptyList()
        // `compound` solo cuenta en inversiones; en los otros tipos se deja lo que hubiera.
        val comp = if (kind == Account.Kind.INVEST) compound else old?.compound
        val a = old?.copy(bank = bank, number = number, currency = currency, kind = kind, rate = rate,
            startDate = startDate, endDate = endDate, compound = comp, holdings = hold, updatedAt = now())
            ?: Account(newId(), bank, number, currency, now(), now(), kind = kind, rate = rate, startDate = startDate, endDate = endDate, compound = comp, holdings = hold)
        s.copy(accounts = s.accounts.upsert(a))
    }

    /** Valores nuevos de las acciones (precio en vivo), sin tocar nada más de la cuenta. */
    fun saveHoldings(id: String, holdings: List<Holding>) = edit { s ->
        val old = s.accounts.find { it.id == id } ?: return@edit s
        s.copy(accounts = s.accounts.upsert(old.copy(holdings = holdings, updatedAt = now())))
    }

    /** El interés de un plazo vencido, como corrección (no es plata nueva: ya contaba en el total). Null si no hay. */
    private fun interestMovement(a: Account, ms: List<Movement>, t: Long): Movement? {
        val interest = Math.round(Calc.extendPlan(a, ms, LocalDate.now()).interest * 100) / 100.0
        if (interest <= 0.005) return null
        val venc = a.endDate?.let { runCatching { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("dd/MM/yyyy")) }.getOrNull() } ?: ""
        return Movement(newId(), a.id, interest, Movement.Kind.SET, t, "Interés del plazo fijo (venció el $venc)", t)
    }

    /**
     * Extiende un plazo vencido: suma el interés al capital y arranca de nuevo desde que venció.
     * `expectedEnd` es el vencimiento que mostraba el diálogo: si cambió (la PC ya lo resolvió), no hace nada.
     * Devuelve si lo hizo.
     */
    fun extendTerm(id: String, rate: Double, end: String, expectedEnd: String?): Boolean {
        var ok = false
        edit { s ->
            if (!Calc.canResolve(s, id, expectedEnd, LocalDate.now())) return@edit s
            val a = s.accounts.first { it.id == id }
            val start = a.endDate ?: return@edit s
            val t = now()
            val extra = listOfNotNull(interestMovement(a, s.movements, t))
            ok = true
            s.copy(
                movements = s.movements + extra,
                accounts = s.accounts.upsert(a.copy(startDate = start, endDate = end, rate = rate, updatedAt = t)),
            )
        }
        return ok
    }

    /**
     * Cierra un plazo vencido: suma el interés, pasa todo a `targetId` (null = una caja nueva del mismo
     * banco y moneda) con una transferencia, mueve ahí las metas atadas al plazo y lo marca cerrado.
     * Todo en un solo cambio. Si el vencimiento ya no es `expectedEnd` (la PC lo resolvió), no hace nada.
     * Devuelve si lo hizo.
     */
    fun closeTerm(id: String, targetId: String?, expectedEnd: String?): Boolean {
        var ok = false
        edit { s ->
            if (!Calc.canResolve(s, id, expectedEnd, LocalDate.now())) return@edit s
            val a = s.accounts.first { it.id == id }
            val t = now()
            var accounts = s.accounts
            val to: String = if (targetId == null) {
                val caja = Account(newId(), a.bank.trim(), "", a.currency, t, t, kind = Account.Kind.SAVINGS)
                accounts = accounts + caja
                caja.id
            } else {
                if (Calc.closeTargets(s, a).options.none { it.id == targetId }) return@edit s
                targetId
            }
            val interest = interestMovement(a, s.movements, t)
            val amount = Math.round((Calc.balance(a.id, s.movements) + (interest?.amount ?: 0.0)) * 100) / 100.0
            val transfer = if (amount > 0.005) {
                val tid = newId()
                listOf(
                    Movement(newId(), a.id, -amount, Movement.Kind.OUT, t, "Cierre del plazo fijo ${a.bank.trim()}", t, transferId = tid),
                    Movement(newId(), to, amount, Movement.Kind.IN, t, "Desde el plazo fijo ${a.bank.trim()}", t, transferId = tid),
                )
            } else emptyList()
            val moved = Calc.retargetGoals(s.goals, a.id, to).associateBy { it.id }
            ok = true
            s.copy(
                movements = s.movements + listOfNotNull(interest) + transfer,
                accounts = accounts.map { if (it.id == a.id) it.copy(closedAt = t, updatedAt = t) else it },
                goals = s.goals.map { g -> moved[g.id]?.copy(updatedAt = t) ?: g },
            )
        }
        return ok
    }

    /** Borra la cuenta y sus movimientos. */
    fun deleteAccount(id: String) = edit { s ->
        val t = now()
        s.copy(
            accounts = s.accounts.map { if (it.id == id) it.copy(deleted = true, updatedAt = t) else it },
            movements = s.movements.map { if (it.accountId == id && !it.deleted) it.copy(deleted = true, updatedAt = t) else it },
        )
    }

    fun addMovement(accountId: String, amount: Double, kind: Movement.Kind, note: String = "", fromEmergency: Boolean = false) = edit { s ->
        val t = now()
        s.copy(movements = s.movements + Movement(newId(), accountId, amount, kind, t, note.trim(), t,
            fromEmergency = fromEmergency && kind == Movement.Kind.OUT))
    }

    /** Corrige un movimiento ya cargado (monto o nota) sin agregar otro. */
    /** Se puede tocar: no es parte de una transferencia ni de una cuenta cerrada. */
    private fun editable(s: Snapshot, id: String): Boolean {
        val m = s.movements.find { it.id == id } ?: return false
        val a = s.accounts.find { it.id == m.accountId } ?: return true
        return Calc.canEditMovement(m, a)
    }

    fun editMovement(id: String, amount: Double, note: String) = edit { s ->
        if (!editable(s, id)) return@edit s
        s.copy(movements = s.movements.map { if (it.id == id) it.copy(amount = amount, note = note.trim(), updatedAt = now()) else it })
    }

    /** Guarda el orden de las cuentas tal como quedó después de arrastrar. */
    fun reorderAccounts(ids: List<String>) = edit { s ->
        val t = now()
        s.copy(accounts = s.accounts.map { a ->
            val i = ids.indexOf(a.id)
            if (i >= 0 && a.order != i) a.copy(order = i, updatedAt = t) else a
        })
    }

    /** Orden de las metas = prioridad (1 la primera). */
    fun reorderGoals(ids: List<String>) = edit { s ->
        val t = now()
        s.copy(goals = s.goals.map { g ->
            val i = ids.indexOf(g.id)
            if (i >= 0 && g.order != i + 1) g.copy(order = i + 1, updatedAt = t) else g
        })
    }

    fun deleteMovement(id: String) = edit { s ->
        if (!editable(s, id)) return@edit s
        s.copy(movements = s.movements.map { if (it.id == id) it.copy(deleted = true, updatedAt = now()) else it })
    }

    fun saveGoal(
        id: String?, name: String, target: Double, currency: Currency, deadline: String, accountId: String?,
        priority: Int? = null, percent: Double? = null, note: String? = null,
    ) = edit { s ->
        val old = s.goals.find { it.id == id }
        val live = s.goals.filter { !it.deleted && it.id != id }
        // Sin `note` (null) queda la que tenía: así no se pierden las notas escritas en la PC.
        val n = note?.trim() ?: old?.note ?: ""
        val g = old?.copy(name = name, target = target, currency = currency, deadline = deadline, accountId = accountId,
            percent = percent, note = n, updatedAt = now())
            ?: Goal(newId(), name, target, currency, deadline, accountId, now(), now(), percent = percent, note = n)
        // La prioridad elegida se inserta en ese lugar y corre a las demás.
        val ordered = live.sortedWith(compareBy({ it.order ?: Int.MAX_VALUE }, { it.deadline })).toMutableList()
        val pos = ((priority ?: old?.order ?: (ordered.size + 1)) - 1).coerceIn(0, ordered.size)
        ordered.add(pos, g)
        val t = now()
        val renum = ordered.mapIndexed { i, x -> if (x.order != i + 1) x.copy(order = i + 1, updatedAt = t) else x }
        s.copy(goals = renum.fold(s.goals) { acc, x -> acc.upsert(x) })
    }

    /** Fondo de emergencia (% del total) y su piso (% del objetivo). Se sincroniza con Mongo. */
    /** Fecha de inicio del ahorro ("AAAA-MM-DD"), o null para sacarla. La misma que se pone en el escritorio. */
    fun saveSavingsStart(date: String?) = edit { s ->
        val c = s.config.copy(savingsStart = date, updatedAt = now())
        s.copy(settings = s.settings.filter { it.id != c.id } + c)
    }

    /** Modo de reparto del saldo entre metas ("NONE", "SEQUENTIAL" o "PERCENT"). Se sincroniza con Mongo. */
    fun saveGoalSplit(mode: String) = edit { s ->
        val c = s.config.copy(goalSplit = mode, updatedAt = now())
        s.copy(settings = s.settings.filter { it.id != c.id } + c)
    }

    fun saveSettings(emergencyPct: Double, floorPct: Double) = edit { s ->
        val c = s.config.copy(emergencyPct = emergencyPct, floorPct = floorPct, updatedAt = now())
        s.copy(settings = s.settings.filter { it.id != c.id } + c)
    }

    fun deleteGoal(id: String) = edit { s ->
        s.copy(goals = s.goals.map { if (it.id == id) it.copy(deleted = true, updatedAt = now()) else it })
    }

    // ---- Gastos recurrentes (las mismas colecciones que el escritorio).

    /**
     * Guarda un gasto. Si cambió el monto o la moneda, el precio nuevo rige desde `priceFrom` y los meses de
     * antes quedan con el que tenían (así el histórico no cambia). Devuelve el id.
     */
    fun saveExpense(id: String?, f: ExpenseForm, priceFrom: String): String {
        var out = id ?: newId()
        edit { s ->
            val t = now()
            val old = s.expenses.find { it.id == id }
            val e = if (old != null) {
                val changed = old.amount != f.amount || old.currency != f.currency
                f.applyTo(old).copy(
                    updatedAt = t,
                    prices = if (changed) Expenses.withPrice(old.copy(from = f.from), f.amount, f.currency, priceFrom) else old.prices,
                )
            } else {
                f.applyTo(Expense(out, createdAt = t, updatedAt = t)).copy(prices = listOf(PricePoint(f.from, f.amount, f.currency)))
            }
            out = e.id
            s.copy(expenses = s.expenses.upsert(e))
        }
        return out
    }

    /** Borra el gasto y lo marcado en sus meses. */
    fun deleteExpense(id: String) = edit { s ->
        val t = now()
        if (s.expenses.none { it.id == id }) return@edit s
        s.copy(
            payments = s.payments.map { if (it.expenseId == id && !it.deleted) it.copy(deleted = true, updatedAt = t) else it },
            expenses = s.expenses.map { if (it.id == id) it.copy(deleted = true, updatedAt = t) else it },
        )
    }

    /** Dar de baja (o volver a dar de alta con null): deja de contar después de `until`. */
    fun endExpense(id: String, until: String?) = edit { s ->
        s.copy(expenses = s.expenses.map { if (it.id == id) it.copy(until = until, updatedAt = now()) else it })
    }

    /** Lo que pasó con un gasto en un mes: pagado (con el monto real) o que no se pagó. */
    fun setPayment(expenseId: String, month: String, status: PaymentStatus, amount: Double, currency: Currency, note: String = "") = edit { s ->
        val pid = Expenses.paymentId(expenseId, month)
        val t = now()
        val old = s.payments.find { it.id == pid }
        val p = (old ?: Payment(pid)).copy(expenseId = expenseId, month = month, status = status, amount = amount,
            currency = currency, at = t, note = note.trim(), updatedAt = t, deleted = false)
        s.copy(payments = s.payments.upsert(p))
    }

    /** Vuelve a lo previsto (borra lo marcado en ese mes). */
    fun clearPayment(expenseId: String, month: String) = edit { s ->
        val pid = Expenses.paymentId(expenseId, month)
        s.copy(payments = s.payments.map { if (it.id == pid && !it.deleted) it.copy(deleted = true, updatedAt = now()) else it })
    }

    /** El documento de listas con `kind` cambiado (la otra lista queda como se ve hoy). */
    private fun listsItem(s: Snapshot, kind: Expenses.ListKind, list: List<String>, t: Long): ExpenseLists {
        val cur = Expenses.listsOf(s)
        val base = (Expenses.listsDoc(s) ?: s.expenseLists.find { it.id == Expenses.LISTS_ID } ?: ExpenseLists())
            .copy(categories = cur.categories, paidWith = cur.paidWith, updatedAt = t, deleted = false)
        return if (kind == Expenses.ListKind.CATEGORIES) base.copy(categories = list) else base.copy(paidWith = list)
    }

    /** Agrega un tipo o una tarjeta a su lista. */
    fun addListItem(kind: Expenses.ListKind, value: String) {
        if (value.isBlank()) return
        edit { s ->
            val item = listsItem(s, kind, Expenses.listWith(Expenses.listsOf(s)[kind], value, true), now())
            s.copy(expenseLists = s.expenseLists.upsert(item))
        }
    }

    /** Quita un tipo o una tarjeta. Los gastos que lo usaban quedan «Sin tipo» o «Sin definir», todo de una vez. */
    fun removeListItem(kind: Expenses.ListKind, value: String) = edit { s ->
        val t = now()
        val users = Expenses.usersOf(s, kind, value).map { it.id }.toSet()
        val item = listsItem(s, kind, Expenses.listWith(Expenses.listsOf(s)[kind], value, false), t)
        s.copy(
            expenses = s.expenses.map { e ->
                if (e.id !in users) e
                else if (kind == Expenses.ListKind.CATEGORIES) e.copy(category = "", updatedAt = t)
                else e.copy(paidWith = "", updatedAt = t)
            },
            expenseLists = s.expenseLists.upsert(item),
        )
    }
}

/** Lo que se carga en el diálogo del gasto. */
data class ExpenseForm(
    val name: String,
    val category: String,
    val amount: Double,
    val currency: Currency,
    val approx: Boolean,
    val auto: Boolean,
    val paidWith: String,
    val day: String,
    val freq: ExpenseFreq,
    val months: List<Int>,
    val from: String,
    val until: String?,
    val note: String,
) {
    fun applyTo(e: Expense) = e.copy(name = name, category = category, amount = amount, currency = currency, approx = approx,
        auto = auto, paidWith = paidWith, day = day, freq = freq, months = months, from = from, until = until, note = note)
}
