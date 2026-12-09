package io.github.missingus3r.alphasavings.logic

import io.github.missingus3r.alphasavings.data.Snapshot
import io.github.missingus3r.alphasavings.data.Synced

/**
 * Sincronización "gana el más nuevo": de cada cosa (por id) queda la versión con `updatedAt` mayor.
 * Lo que el teléfono tiene más nuevo que Mongo (o que Mongo no tiene) es lo que hay que subir.
 */
object Merge {
    fun <T : Synced> lists(local: List<T>, remote: List<T>): List<T> {
        val byId = LinkedHashMap<String, T>()
        for (x in local) byId[x.id] = x
        for (r in remote) {
            val l = byId[r.id]
            if (l == null || r.updatedAt > l.updatedAt) byId[r.id] = r
        }
        return byId.values.toList()
    }

    fun snapshots(local: Snapshot, remote: Snapshot) = Snapshot(
        accounts = lists(local.accounts, remote.accounts),
        movements = lists(local.movements, remote.movements),
        goals = lists(local.goals, remote.goals),
        settings = lists(local.settings, remote.settings),
        expenses = lists(local.expenses, remote.expenses),
        payments = lists(local.payments, remote.payments),
        expenseLists = lists(local.expenseLists, remote.expenseLists),
    )

    fun <T : Synced> toPush(merged: List<T>, remote: List<T>): List<T> {
        val r = remote.associateBy { it.id }
        return merged.filter { m -> r[m.id].let { it == null || m.updatedAt > it.updatedAt } }
    }
}
