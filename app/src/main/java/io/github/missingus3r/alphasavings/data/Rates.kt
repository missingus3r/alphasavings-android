package io.github.missingus3r.alphasavings.data

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.HttpURLConnection
import java.net.URL

data class Rate(val uyuPerUsd: Double, val at: Long)

/**
 * Cotización del dólar en pesos (open.er-api.com, sin clave). Se guarda la última para usarla sin
 * internet; se refresca como mucho cada 6 horas.
 */
class Rates(private val prefs: SharedPreferences) {
    private val _rate = MutableStateFlow(
        Rate(prefs.getFloat("rate", DEFAULT.toFloat()).toDouble(), prefs.getLong("rateAt", 0)),
    )
    val rate: StateFlow<Rate> = _rate.asStateFlow()

    suspend fun refresh(force: Boolean = false) = withContext(Dispatchers.IO) {
        if (!force && System.currentTimeMillis() - _rate.value.at < 6 * 3600_000L) return@withContext
        runCatching {
            val conn = URL(URL_USD).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val uyu = Json.parseToJsonElement(body).jsonObject["rates"]!!.jsonObject["UYU"]!!.jsonPrimitive.double
            require(uyu > 1)
            val r = Rate(uyu, System.currentTimeMillis())
            prefs.edit().putFloat("rate", uyu.toFloat()).putLong("rateAt", r.at).apply()
            _rate.value = r
        }.onFailure { System.err.println("[Rates] $it") }
    }

    companion object {
        const val URL_USD = "https://open.er-api.com/v6/latest/USD"
        /** Solo hasta la primera cotización real. */
        const val DEFAULT = 40.0
    }
}
