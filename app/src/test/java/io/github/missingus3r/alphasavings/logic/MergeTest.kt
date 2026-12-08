package io.github.missingus3r.alphasavings.logic

import org.junit.Assert.assertEquals
import org.junit.Test
import io.github.missingus3r.alphasavings.data.Account
import io.github.missingus3r.alphasavings.data.Currency

class MergeTest {
    private fun a(id: String, bank: String, t: Long, deleted: Boolean = false) =
        Account(id, bank, "1", Currency.UYU, 0, t, deleted)

    @Test fun newestWinsEachWay() {
        val local = listOf(a("1", "local-nuevo", 5), a("2", "local-viejo", 1), a("3", "solo-local", 1))
        val remote = listOf(a("1", "remoto-viejo", 2), a("2", "remoto-nuevo", 9), a("4", "solo-remoto", 1))
        val merged = Merge.lists(local, remote).associateBy { it.id }
        assertEquals("local-nuevo", merged["1"]!!.bank)
        assertEquals("remoto-nuevo", merged["2"]!!.bank)
        assertEquals("solo-local", merged["3"]!!.bank)
        assertEquals("solo-remoto", merged["4"]!!.bank)
        assertEquals(setOf("1", "3"), Merge.toPush(merged.values.toList(), remote).map { it.id }.toSet())
    }

    @Test fun deletionTravelsAsNewerVersion() {
        val merged = Merge.lists(listOf(a("1", "x", 1)), listOf(a("1", "x", 3, deleted = true)))
        assertEquals(true, merged.single().deleted)
    }
}
