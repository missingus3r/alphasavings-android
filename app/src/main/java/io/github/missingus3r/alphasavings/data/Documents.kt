package io.github.missingus3r.alphasavings.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.bson.Document
import java.io.File
import java.security.MessageDigest

/**
 * Documentos (recibos de sueldo, resúmenes de tarjeta, AFAP, comprobantes) y sus métricas. Los carga un programa
 * aparte y la app solo los muestra: a propósito NO son [Synced], así ni la mezcla ni la subida los aceptan.
 */
enum class DocKind { SALARY, CARD, AFAP, RECEIPT }

@Serializable
data class DocAmount(val label: String = "", val value: Double = 0.0, val currency: Currency = Currency.UYU)

/** `id` = sha256 del contenido, en hexadecimal: con eso se pide y con eso se revisa. */
@Serializable
data class DocFile(val id: String, val name: String = "", val mime: String = "", val size: Long = 0)

@Serializable
data class Doc(
    val id: String,
    val kind: DocKind,
    /** Quién lo emitió. */
    val entity: String = "",
    val title: String = "",
    /** "AAAA-MM". */
    val month: String,
    /** Fecha de pago o de vencimiento (ISO), si se conoce. */
    val date: String? = null,
    val amounts: List<DocAmount> = emptyList(),
    val files: List<DocFile> = emptyList(),
    val note: String = "",
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

@Serializable
data class SalaryYear(val year: Int, val months: Int = 0, val net: Double = 0.0, val stage: String? = null)

/** Pesos y dólares, cada uno en lo suyo. `name`: la tarjeta o el tipo de gasto. */
@Serializable
data class CardPart(val name: String = "", val uyu: Double = 0.0, val usd: Double = 0.0)

@Serializable
data class CardMonth(
    val month: String,
    val cards: List<CardPart> = emptyList(),
    val categories: List<CardPart> = emptyList(),
    /** Intereses y comisiones (ya están contados en el total). */
    val financial: CardPart = CardPart(),
    /** Tarjetas a las que les falta el resumen de ese mes. */
    val missing: List<String> = emptyList(),
)

@Serializable
data class CardBalance(val name: String = "", val month: String, val due: String? = null, val uyu: Double = 0.0, val usd: Double = 0.0)

@Serializable
data class AfapPoint(val date: String, val balance: Double = 0.0, val contributed: Double = 0.0, val gain: Double = 0.0, val fees: Double = 0.0)

/** Un documento de `metricas` por `id` ("sueldo", "tarjetas", "afap"), cada uno con lo suyo. */
@Serializable
data class Metric(
    val id: String,
    val years: List<SalaryYear> = emptyList(),
    val months: List<CardMonth> = emptyList(),
    val balances: List<CardBalance> = emptyList(),
    val points: List<AfapPoint> = emptyList(),
    val updatedAt: Long = 0,
    val deleted: Boolean = false,
)

/** Cuántos documentos hay en una colección y la suma de sus `updatedAt`: si no cambió, no se baja de nuevo. */
@Serializable
data class Fingerprint(val n: Long = 0, val t: Long = 0) {
    companion object {
        /** Lo que devuelve el `$group` de [pipeline] (nada, si la colección está vacía o no existe). */
        fun of(d: Document?) = Fingerprint(num(d?.get("n")), num(d?.get("t")))
        private fun num(v: Any?) = (v as? Number)?.toLong() ?: 0

        val pipeline: List<Document>
            get() = listOf(Document("\$group", Document("_id", null).append("n", Document("\$sum", 1)).append("t", Document("\$sum", "\$updatedAt"))))
    }
}

/** La copia en el teléfono. Con cada parte se guarda la huella que tenía la base al bajarla. */
@Serializable
data class DocsCopy(
    val documents: List<Doc> = emptyList(),
    val metrics: List<Metric> = emptyList(),
    val documentsPrint: Fingerprint = Fingerprint(),
    val metricsPrint: Fingerprint = Fingerprint(),
    /** Versión del formato: al cambiar el modelo se sube, y todo se baja de nuevo. */
    val format: Int = 0,
) {
    fun metric(id: String): Metric? = metrics.firstOrNull { it.id == id && !it.deleted }

    companion object { const val FORMAT = 1 }
}

/** Guarda la copia en un archivo propio, aparte de los datos que se sincronizan. */
class DocsStore(private val file: File) {
    private val _copy = MutableStateFlow(load())
    val copy: StateFlow<DocsCopy> = _copy.asStateFlow()

    private fun load(): DocsCopy =
        runCatching { json.decodeFromString<DocsCopy>(file.readText()) }.getOrNull()?.takeIf { it.format == DocsCopy.FORMAT } ?: DocsCopy()

    @Synchronized
    fun replace(c: DocsCopy) {
        val next = c.copy(format = DocsCopy.FORMAT)
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(json.encodeToString(next))
        if (!tmp.renameTo(file)) { file.writeText(tmp.readText()); tmp.delete() }
        _copy.value = next
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        /** Un documento de Mongo, o null si no se entiende (un tipo nuevo, un mes mal escrito…): se saltea. */
        fun <T> read(ser: KSerializer<T>, d: Document): T? {
            val id = d["_id"]?.toString()
            d.remove("_id")
            if (!d.containsKey("id") && id != null) d["id"] = id
            return runCatching { json.decodeFromJsonElement(ser, Bson.toJson(d)) }
                .onFailure { System.err.println("[Docs] no se pudo leer un documento: ${it.javaClass.simpleName}") }
                .getOrNull()
        }

        private val MONTH = Regex("^\\d{4}-(0[1-9]|1[0-2])$")
        private val DAY = Regex("^\\d{4}-(0[1-9]|1[0-2])-\\d{2}")

        fun readDoc(d: Document): Doc? = read(Doc.serializer(), d)?.takeIf { MONTH.matches(it.month) }
            ?.let { if (it.date == null || DAY.containsMatchIn(it.date)) it else it.copy(date = null) }

        /** Las filas con fechas que no se entienden se sacan: la pantalla las corta por posición. */
        fun readMetric(d: Document): Metric? = read(Metric.serializer(), d)?.let { m ->
            m.copy(
                months = m.months.filter { MONTH.matches(it.month) }.sortedBy { it.month },
                balances = m.balances.filter { MONTH.matches(it.month) }.map { b -> if (b.due == null || DAY.containsMatchIn(b.due)) b else b.copy(due = null) },
                points = m.points.filter { DAY.containsMatchIn(it.date) }.sortedBy { it.date },
            )
        }
    }
}

/**
 * Los archivos de los documentos (`documentos_archivos`): cada uno se baja la primera vez que se abre y queda en
 * `dir`, que está en el caché (Android lo puede vaciar y no entra en la copia de seguridad).
 */
class DocFiles(private val dir: File, private val download: suspend (String) -> ByteArray) {
    /** El archivo listo para abrir. Falla con un motivo que se le puede mostrar al usuario. */
    suspend fun get(f: DocFile): File = withContext(Dispatchers.IO) {
        val path = localPath(dir, f)
        if (path.isFile && sha256(path.readBytes()) == f.id) return@withContext path
        val bytes = download(f.id)
        check(sha256(bytes) == f.id) { "el archivo de la base no coincide con el que se cargó" }
        val folder = path.parentFile!!
        check(folder.isDirectory || folder.mkdirs()) { "no se pudo guardar en el teléfono" }
        val tmp = File(folder, path.name + ".tmp")
        tmp.writeBytes(bytes)
        check(tmp.renameTo(path)) { "no se pudo guardar en el teléfono" }
        path
    }

    companion object {
        private val SHA = Regex("^[0-9a-f]{64}$")

        fun sha256(b: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(b).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }

        /** Solo se abren estos tipos; la extensión sale de acá y no del nombre. */
        fun extension(mime: String): String? = when (mime) {
            "application/pdf" -> "pdf"
            "image/jpeg" -> "jpg"
            "image/png" -> "png"
            "text/csv" -> "csv"
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
            else -> null
        }

        private fun safeStem(name: String): String =
            name.substringBeforeLast('.').map { if (it.isLetterOrDigit() || it in " -_()") it else '_' }.joinToString("")
                .take(80).trim().ifEmpty { "documento" }

        /** `<dir>/<sha256 corto>/<nombre>.<ext>`: nunca sale de `dir`. */
        fun localPath(dir: File, f: DocFile): File {
            require(SHA.matches(f.id)) { "el archivo tiene un identificador inválido" }
            val ext = requireNotNull(extension(f.mime)) { "no se abren archivos de tipo «${f.mime}»" }
            return File(File(dir, f.id.take(16)), safeStem(f.name) + "." + ext)
        }
    }
}
