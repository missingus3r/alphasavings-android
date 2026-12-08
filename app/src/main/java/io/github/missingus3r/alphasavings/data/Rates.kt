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

/**
 * `uyuPerUsd` es lo que usa Ahorros; `perUsd` tiene todas las monedas de la misma consulta
 * (cuántas unidades de cada una vale un dólar), para Mercados y la calculadora.
 */
data class Rate(val uyuPerUsd: Double, val at: Long, val perUsd: Map<String, Double> = emptyMap())

/**
 * Cotización del dólar en pesos (open.er-api.com, sin clave). Se guarda la última para usarla sin
 * internet; se refresca como mucho cada 6 horas.
 */
class Rates(private val prefs: SharedPreferences) {
    private val _rate = MutableStateFlow(
        Rate(prefs.getFloat("rate", DEFAULT.toFloat()).toDouble(), prefs.getLong("rateAt", 0), loadAll()),
    )

    private fun loadAll(): Map<String, Double> = runCatching {
        Json.parseToJsonElement(prefs.getString("rates", "{}")!!).jsonObject.mapValues { it.value.jsonPrimitive.double }
    }.getOrDefault(emptyMap())
    val rate: StateFlow<Rate> = _rate.asStateFlow()

    suspend fun refresh(force: Boolean = false) = withContext(Dispatchers.IO) {
        if (!force && System.currentTimeMillis() - _rate.value.at < 6 * 3600_000L) return@withContext
        runCatching {
            val conn = URL(URL_USD).openConnection() as HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val all = Json.parseToJsonElement(body).jsonObject["rates"]!!.jsonObject
            val uyu = all["UYU"]!!.jsonPrimitive.double
            require(uyu > 1)
            val keep = all.filterKeys { it in CURRENCIES.map { c -> c.first } }.mapValues { it.value.jsonPrimitive.double }
            val r = Rate(uyu, System.currentTimeMillis(), keep)
            prefs.edit().putFloat("rate", uyu.toFloat()).putLong("rateAt", r.at)
                .putString("rates", kotlinx.serialization.json.JsonObject(keep.mapValues { kotlinx.serialization.json.JsonPrimitive(it.value) }).toString())
                .apply()
            _rate.value = r
        }.onFailure { System.err.println("[Rates] $it") }
    }

    companion object {
        const val URL_USD = "https://open.er-api.com/v6/latest/USD"
        /** Solo hasta la primera cotización real. */
        const val DEFAULT = 40.0

        /** Monedas que se muestran en Mercados y en la calculadora (código, nombre). */
        val CURRENCIES = listOf(
            "USD" to "Dólar", "UYU" to "Peso uruguayo", "EUR" to "Euro", "ARS" to "Peso argentino",
            "BRL" to "Real", "GBP" to "Libra", "CLP" to "Peso chileno", "PYG" to "Guaraní",
            "MXN" to "Peso mexicano", "JPY" to "Yen", "CNY" to "Yuan", "CHF" to "Franco suizo",
        )
    }
}
