package io.github.missingus3r.alphasavings

import android.app.Application
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import io.github.missingus3r.alphasavings.data.DocFiles
import io.github.missingus3r.alphasavings.data.DocsStore
import io.github.missingus3r.alphasavings.data.Markets
import io.github.missingus3r.alphasavings.data.MongoGateway
import io.github.missingus3r.alphasavings.data.Rates
import io.github.missingus3r.alphasavings.data.Store
import io.github.missingus3r.alphasavings.data.Sync
import java.io.File

/**
 * Arma todo una vez. Mientras la app está abierta sincroniza al entrar, un ratito después de cada
 * cambio y cada 2 minutos (por si se cargó algo desde otro lado).
 */
class App : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs by lazy { getSharedPreferences("ahorros", Context.MODE_PRIVATE) }
    val store by lazy { Store(File(filesDir, "ahorros.json")) }
    /** La URI guardada en Ajustes gana; si no hay, la que vino al compilar (local.properties). */
    val gateway by lazy { MongoGateway(prefs.getString("mongoUri", null) ?: BuildConfig.MONGO_URI) }
    /** Copia de solo lectura de Documentos: fuera de la copia de seguridad (se vuelve a bajar sola). */
    val docs by lazy { DocsStore(File(noBackupFilesDir, "documentos.json")) }
    val docFiles by lazy { DocFiles(File(cacheDir, "documentos"), gateway::documentFile) }
    val sync by lazy { Sync(store, gateway, docs) }
    val rates by lazy { Rates(prefs) }
    val markets by lazy { Markets() }

    /** Prueba una URI sin tocar la conexión en uso: latencia en ms o el motivo del error. */
    suspend fun testUri(uri: String): Result<Long> {
        val g = MongoGateway(uri.trim(), retryAfterMs = 0)
        return try { g.ping() } finally { g.close() }
    }

    /** Ajustes → Guardar y conectar: si la URI conecta, queda guardada y se sincroniza con ella. */
    suspend fun saveUri(uri: String): Result<Long> {
        val r = testUri(uri)
        if (r.isSuccess) {
            prefs.edit().putString("mongoUri", uri.trim()).apply()
            gateway.use(uri.trim())
            sync.run()
        }
        return r
    }

    private var loop: Job? = null
    private var pending: Job? = null

    override fun onCreate() {
        super.onCreate()
        store.onLocalChange = {
            pending?.cancel()
            pending = scope.launch { delay(1500); sync.run() }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                loop = scope.launch {
                    launch { rates.refresh() }
                    while (isActive) {
                        sync.run()
                        delay(120_000)
                    }
                }
            }

            override fun onStop(owner: LifecycleOwner) {
                loop?.cancel()
                // Lo último cargado sube aunque se cierre la app enseguida.
                scope.launch { sync.run() }
            }
        })
    }
}
