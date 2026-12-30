package io.github.missingus3r.alphasavings.data

import com.mongodb.ConnectionString
import com.mongodb.MongoClientSettings
import com.mongodb.MongoSecurityException
import com.mongodb.MongoTimeoutException
import com.mongodb.client.model.Filters
import com.mongodb.connection.TransportSettings
import com.mongodb.kotlin.client.coroutine.MongoClient
import io.netty.handler.ssl.SslContextBuilder
import io.netty.handler.ssl.SslProvider
import com.mongodb.kotlin.client.coroutine.MongoDatabase
import com.mongodb.spi.dns.DnsClient
import com.mongodb.spi.dns.DnsException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.bson.Document
import org.bson.types.Binary

import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

enum class FailKind { TIMEOUT, DNS, AUTH, IP_NOT_ALLOWED, OTHER }

sealed interface MongoState {
    data object Idle : MongoState
    data object Connecting : MongoState
    data class Connected(val at: Long) : MongoState
    data class Failed(val reason: String, val kind: FailKind, val at: Long) : MongoState
}

/**
 * Única conexión a la base `ahorros` (mismo cluster que el dashboard del desktop). Perezosa:
 * se abre en el primer `db()` y, si falla, el próximo intento vuelve a probar.
 * Nunca tira: `db()` devuelve null y `state` dice por qué.
 */
class MongoGateway(
    uri: String,
    private val dbName: String = DB_NAME,
    private val dnsClient: DnsClient = DnsJavaClient(),
    private val timeoutMs: Long = TIMEOUT_MS,
    /** Tras un fallo, cuánto se devuelve null sin reintentar (que N pantallas no esperen N timeouts). */
    private val retryAfterMs: Long = RETRY_AFTER_MS,
) {

    /** La URI en uso; se cambia con [use] (Ajustes → Base de datos). */
    @Volatile var uri: String = uri
        private set

    private val _state = MutableStateFlow<MongoState>(MongoState.Idle)
    val state: StateFlow<MongoState> = _state.asStateFlow()

    private val lock = Mutex()
    private var client: MongoClient? = null
    @Volatile private var database: MongoDatabase? = null
    @Volatile private var failedAt = 0L

    suspend fun db(): MongoDatabase? {
        database?.let { return it }
        if (recentlyFailed()) return null
        return lock.withLock { database ?: if (recentlyFailed()) null else connect() }
    }

    /** Cambia de base: cierra la conexión actual y la próxima consulta abre la nueva. */
    suspend fun use(newUri: String) = lock.withLock {
        runCatching { client?.close() }
        client = null
        database = null
        failedAt = 0
        uri = newUri
        _state.value = MongoState.Idle
    }

    /** Cierra la conexión (para las pruebas de una URI antes de guardarla). */
    fun close() {
        runCatching { client?.close() }
        client = null
        database = null
    }

    /** Latencia de un `ping` en ms, o el motivo del error. Reintenta aunque haya fallado hace poco. */
    suspend fun ping(): Result<Long> {
        failedAt = 0
        val db = db() ?: return Result.failure(IllegalStateException(failure() ?: "sin conexión"))
        return try {
            val t0 = System.nanoTime()
            db.runCommand(Document("ping", 1))
            val ms = (System.nanoTime() - t0) / 1_000_000
            // El ping anda sin usuario: listar las colecciones sí pide permiso de lectura, así una
            // URI sin usuario y contraseña no queda como "conectada".
            db.runCommand(Document("listCollections", 1).append("nameOnly", true).append("authorizedCollections", true))
            Result.success(ms)
        } catch (e: Exception) {
            noteFailure(e)
            val msg = e.message.orEmpty()
            Result.failure(IllegalStateException(
                if ("Unauthorized" in msg || "requires authentication" in msg || "code 13" in msg)
                    "conecta, pero falta el usuario y la contraseña (mongodb+srv://USUARIO:CONTRASEÑA@…)"
                else failure() ?: msg,
            ))
        }
    }

    /** El contenido de un archivo de Documentos (`_id` = sha256). Se pide de a uno: la colección entera pesa mucho. */
    suspend fun documentFile(id: String): ByteArray {
        failedAt = 0   // lo pidió el usuario: probar aunque haya fallado hace poco
        val db = db() ?: throw IllegalStateException(failure() ?: "sin conexión")
        val d = try {
            db.getCollection<Document>("documentos_archivos").find(Filters.eq("_id", id)).firstOrNull()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            noteFailure(e)
            throw IllegalStateException(describe(classify(e), e), e)
        }
        checkNotNull(d) { "el archivo no está en la base" }
        return checkNotNull(d["data"] as? Binary) { "el archivo está mal guardado en la base" }.data
    }

    private fun recentlyFailed() = failedAt > 0 && System.currentTimeMillis() - failedAt < retryAfterMs

    /** Lo llaman los repos ante un error: si es de conexión, el estado lo refleja. */
    fun noteFailure(e: Throwable) {
        val kind = classify(e)
        if (kind == FailKind.OTHER) return   // error de la consulta, no de la conexión
        _state.value = MongoState.Failed(describe(kind, e), kind, System.currentTimeMillis())
    }

    private fun failure(): String? = (state.value as? MongoState.Failed)?.reason

    /**
     * Con tope propio además del del driver: si un callback interno del driver
     * revienta (pasó con una clase que falta en Android), su timeout nunca
     * llega y la app quedaba en "Conectando…" para siempre.
     */
    private suspend fun connect(): MongoDatabase? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(timeoutMs * 2) { open() } ?: database ?: run {
            if (_state.value !is MongoState.Failed) {
                failedAt = System.currentTimeMillis()
                _state.value = MongoState.Failed("Mongo no respondió a tiempo", FailKind.TIMEOUT, failedAt)
            }
            null
        }
    }

    private suspend fun open(): MongoDatabase? {
        if (uri.isBlank()) {
            _state.value = MongoState.Failed("no hay URI de Mongo (Ajustes → Base de datos)", FailKind.OTHER, System.currentTimeMillis())
            return null
        }
        _state.value = MongoState.Connecting
        var c: MongoClient? = null
        return try {
            // El TXT del SRV se resuelve en el constructor de ConnectionString:
            // sin el DnsClient acá, el driver usa JNDI, que Android no tiene.
            val cs = try {
                ConnectionString(uri, dnsClient)
            } catch (e: IllegalArgumentException) {
                _state.value = MongoState.Failed("la URI no es válida: ${e.message}", FailKind.OTHER, System.currentTimeMillis())
                failedAt = System.currentTimeMillis()
                return null
            }
            val settings = MongoClientSettings.builder()
                .applyConnectionString(cs)
                .dnsClient(dnsClient)
                // En Android el transporte async por defecto (tlschannel) cierra el
                // canal en el primer envío; con Netty + el TLS del sistema anda.
                .transportSettings(
                    TransportSettings.nettyBuilder()
                        .sslContext(SslContextBuilder.forClient().sslProvider(SslProvider.JDK).build())
                        .build(),
                )
                .applyToClusterSettings { it.serverSelectionTimeout(timeoutMs, TimeUnit.MILLISECONDS) }
                .applyToSocketSettings { it.connectTimeout(timeoutMs, TimeUnit.MILLISECONDS) }
                .build()
            c = MongoClient.create(settings)
            val db = c.getDatabase(dbName)
            db.runCommand(Document("ping", 1))   // fuerza la selección de servidor acá
            client = c
            database = db
            failedAt = 0
            _state.value = MongoState.Connected(System.currentTimeMillis())
            db
        } catch (e: CancellationException) {
            runCatching { c?.close() }
            _state.value = MongoState.Idle   // se canceló quien esperaba: no es un fallo
            throw e
        } catch (e: Throwable) {
            // Throwable: un Error del driver (p. ej. una clase que falta en Android)
            // tampoco puede tirar la app.
            runCatching { c?.close() }
            // El detalle del driver (estado de cada servidor) sale a logcat como System.err.
            System.err.println("[MongoGateway] connect: $e")
            val kind = classify(e)
            failedAt = System.currentTimeMillis()
            _state.value = MongoState.Failed(describe(kind, e), kind, failedAt)
            null
        }
    }

    companion object {
        const val DB_NAME = "ahorros"
        const val TIMEOUT_MS = 8_000L
        const val RETRY_AFTER_MS = 5_000L

        private val DNS_HINTS = listOf("UnknownHost", "Unable to resolve host", "No address associated", "nodename nor servname", "Name or service not known")

        fun classify(e: Throwable): FailKind {
            var t: Throwable? = e
            while (t != null) {
                when (t) {
                    is MongoSecurityException -> return FailKind.AUTH
                    is DnsException, is UnknownHostException -> return FailKind.DNS
                    is MongoTimeoutException -> {
                        // Atlas corta el TLS a las IP fuera del Access List: el
                        // driver lo ve como servidores que no responden.
                        val msg = t.message.orEmpty()
                        // Un servidor que no existe también llega como timeout, con el
                        // UnknownHostException adentro del texto (y un MongoSocketException).
                        if (DNS_HINTS.any { it in msg }) return FailKind.DNS
                        return if ("SSLHandshake" in msg || "Connection reset" in msg ||
                            "Remotely closed" in msg || "SocketException" in msg
                        ) FailKind.IP_NOT_ALLOWED else FailKind.TIMEOUT
                    }
                }
                t = t.cause
            }
            return FailKind.OTHER
        }

        fun describe(kind: FailKind, e: Throwable): String = when (kind) {
            FailKind.AUTH -> "usuario o contraseña de Mongo rechazados"
            FailKind.DNS -> "no se encontró el servidor (revisá la dirección del cluster)"
            FailKind.IP_NOT_ALLOWED -> "Atlas no acepta esta IP (Network Access)"
            FailKind.TIMEOUT -> "Mongo no respondió a tiempo"
            FailKind.OTHER -> e.message ?: e.javaClass.simpleName
        }
    }
}
