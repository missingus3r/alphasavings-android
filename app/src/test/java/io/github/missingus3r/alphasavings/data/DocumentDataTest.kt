package io.github.missingus3r.alphasavings.data

import kotlinx.coroutines.runBlocking
import org.bson.Document
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** Documentos: leer lo que escribe el programa de la PC, la copia local y los archivos bajados. */
class DocumentDataTest {
    private fun d(vararg p: Pair<String, Any?>) = Document(mapOf(*p))
    private fun tempDir(): File = Files.createTempDirectory("docs").toFile().apply { deleteOnExit() }

    @Test fun readsADocumentWithDefaults() {
        val x = DocsStore.readDoc(d("_id" to "d", "kind" to "CARD", "month" to "2026-01", "date" to null, "updatedAt" to 1796694608213.0, "futuro" to 1,
            "amounts" to listOf(d("label" to "Total a pagar", "value" to 100)), "files" to listOf(d("id" to "ab", "name" to "x.pdf"))))!!
        assertEquals("d", x.id)
        assertEquals(DocAmount("Total a pagar", 100.0, Currency.UYU), x.amounts.single())
        assertEquals(0L, x.files.single().size)
        assertEquals(1796694608213L, x.updatedAt)
        assertNull(x.date)
    }

    @Test fun skipsWhatItCannotUnderstand() {
        assertNull(DocsStore.readDoc(d("_id" to "d", "kind" to "OTRO", "month" to "2026-01")))
        assertNull(DocsStore.readDoc(d("_id" to "d", "kind" to "CARD", "month" to "enero")))
        // Una fecha rota no pierde el documento.
        assertNull(DocsStore.readDoc(d("_id" to "d", "kind" to "CARD", "month" to "2026-01", "date" to "pronto"))!!.date)
    }

    @Test fun readsMetricsSortedAndWithoutBrokenRows() {
        val m = DocsStore.readMetric(d("_id" to "tarjetas", "id" to "tarjetas", "updatedAt" to 5L,
            "months" to listOf(d("month" to "2026-02", "cards" to listOf(d("name" to "Roja", "uyu" to 10, "usd" to 1.5)), "financial" to d("uyu" to 2, "usd" to 0)),
                d("month" to "2026-01"), d("month" to "??")),
            "balances" to listOf(d("name" to "Roja", "month" to "2026-02", "due" to "2026-03-06", "uyu" to 7, "usd" to 0))))!!
        assertEquals(listOf("2026-01", "2026-02"), m.months.map { it.month })
        assertEquals(CardPart("Roja", 10.0, 1.5), m.months[1].cards.single())
        assertEquals("2026-03-06", m.balances.single().due)
        val s = DocsStore.readMetric(d("_id" to "sueldo", "years" to listOf(d("year" to 2025, "months" to 12, "net" to 99.5, "stage" to null))))!!
        assertEquals(SalaryYear(2025, 12, 99.5), s.years.single())
    }

    @Test fun fingerprintComesFromAnyNumber() {
        assertEquals(Fingerprint(3, 1796694608213L), Fingerprint.of(d("_id" to null, "n" to 3, "t" to 1796694608213.0)))
        assertEquals(Fingerprint(), Fingerprint.of(null))
    }

    @Test fun theCopySurvivesAndAnotherFormatStartsEmpty() {
        val f = File(tempDir(), "documentos.json")
        DocsStore(f).replace(DocsCopy(listOf(Doc("d", DocKind.AFAP, month = "2026-06")), listOf(Metric("afap")), Fingerprint(1, 9), Fingerprint(1, 2)))
        val again = DocsStore(f).copy.value
        assertEquals(listOf("d"), again.documents.map { it.id })
        assertEquals(Fingerprint(1, 9), again.documentsPrint)
        assertEquals("afap", again.metric("afap")?.id)
        f.writeText(f.readText().replace("\"format\":${DocsCopy.FORMAT}", "\"format\":0"))
        assertEquals(DocsCopy(), DocsStore(f).copy.value)
    }

    private val bytes = "hola".toByteArray()
    private val sha = DocFiles.sha256(bytes)

    @Test fun knownHash() = assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", DocFiles.sha256("abc".toByteArray()))

    @Test fun pathsStayInsideTheFolder() {
        val dir = File("datos")
        fun path(name: String, mime: String) = DocFiles.localPath(dir, DocFile(sha, name, mime)).path
        val base = File(dir, sha.take(16)).path + File.separator
        assertEquals(base + "Recibo_ enero.pdf", path("Recibo, enero.pdf", "application/pdf"))
        assertEquals(base + "______malo.pdf", path("../../malo.exe", "application/pdf"))
        assertEquals(base + "documento.png", path("", "image/png"))
        assertTrue(runCatching { path("x.apk", "application/vnd.android.package-archive") }.isFailure)
        assertTrue(runCatching { DocFiles.localPath(dir, DocFile("../otra", "x.pdf", "application/pdf")) }.isFailure)
    }

    @Test fun downloadsOnceAndChecksTheContent() = runBlocking {
        var asked = 0
        val dir = tempDir()
        val files = DocFiles(dir) { asked++; bytes }
        val f = DocFile(sha, "a.pdf", "application/pdf")
        val path = files.get(f)
        assertArrayEquals(bytes, path.readBytes())
        files.get(f)
        assertEquals(1, asked)
        // Una copia dañada se baja de nuevo.
        path.writeText("rota")
        assertArrayEquals(bytes, files.get(f).readBytes())
        assertEquals(2, asked)
    }

    @Test fun aFileThatDoesNotMatchIsNotSaved() = runBlocking {
        val dir = tempDir()
        val r = runCatching { DocFiles(dir) { "otra cosa".toByteArray() }.get(DocFile(sha, "a.pdf", "application/pdf")) }
        assertTrue(r.isFailure)
        assertFalse(dir.walk().any { it.isFile })
    }
}
