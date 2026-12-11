package io.github.missingus3r.alphasavings.data

import android.util.Base64
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/** Un símbolo de la pestaña Mercados. `id` = "bn:BTCUSDT" (Binance) o "yf:GC=F" (Yahoo). */
data class Symbol(val id: String, val name: String, val group: String, val perGram: Boolean = false)

data class Quote(val price: Double, val changePct: Double?, val prevClose: Double? = null, val at: Long = System.currentTimeMillis())

/** Precio de una acción para las cuentas de Acciones: el último, el cierre anterior (para la ganancia del día) y la moneda. */
data class StockQuote(val price: Double, val prevClose: Double?, val currency: String, val name: String? = null)

/**
 * Lo principal de AlphaMarkets, resumido: las mismas fuentes (Binance para cripto, el canal en vivo
 * no oficial de Yahoo para bolsa y metales) y una foto inicial por REST. Solo corre mientras la
 * pestaña está a la vista.
 */
class Markets {
    companion object {
        val SYMBOLS = listOf(
            Symbol("bn:BTCUSDT", "Bitcoin", "Cripto"),
            Symbol("bn:ETHUSDT", "Ethereum", "Cripto"),
            Symbol("bn:SOLUSDT", "Solana", "Cripto"),
            Symbol("bn:XRPUSDT", "XRP", "Cripto"),
            Symbol("bn:BNBUSDT", "BNB", "Cripto"),
            Symbol("yf:^GSPC", "S&P 500", "Bolsa"),
            Symbol("yf:^IXIC", "Nasdaq", "Bolsa"),
            Symbol("yf:^DJI", "Dow Jones", "Bolsa"),
            Symbol("yf:AAPL", "Apple", "Bolsa"),
            Symbol("yf:NVDA", "Nvidia", "Bolsa"),
            Symbol("yf:MSFT", "Microsoft", "Bolsa"),
            Symbol("yf:GC=F", "Oro", "Metales", perGram = true),
            Symbol("yf:SI=F", "Plata", "Metales", perGram = true),
            Symbol("yf:PL=F", "Platino", "Metales", perGram = true),
            Symbol("yf:HG=F", "Cobre (libra)", "Metales"),
        )
        const val GRAMS_PER_TROY_OZ = 31.1034768
        private const val UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0 Safari/537.36"
    }

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    private val json = Json { ignoreUnknownKeys = true }

    private val _quotes = MutableStateFlow<Map<String, Quote>>(emptyMap())
    val quotes: StateFlow<Map<String, Quote>> = _quotes.asStateFlow()

    /** "binance" / "yahoo" → conectado o no. */
    private val _live = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val live: StateFlow<Map<String, Boolean>> = _live.asStateFlow()

    private var job: Job? = null
    private val sockets = mutableListOf<WebSocket>()

    private val binance get() = SYMBOLS.filter { it.id.startsWith("bn:") }.map { it.id.removePrefix("bn:") }
    private val yahoo get() = SYMBOLS.filter { it.id.startsWith("yf:") }.map { it.id.removePrefix("yf:") }

    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        job = scope.launch(Dispatchers.IO) {
            launch { snapshot() }
            launch { keep("binance") { l -> openBinance(l) } }
            launch { keep("yahoo") { l -> openYahoo(l) } }
            // La foto por REST se repite cada minuto: con el mercado cerrado Yahoo no transmite.
            while (isActive) { delay(60_000); snapshot() }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        synchronized(sockets) { sockets.forEach { it.cancel() }; sockets.clear() }
        _live.value = emptyMap()
    }

    private fun put(id: String, f: (Quote?) -> Quote?) = _quotes.update { m -> f(m[id])?.let { m + (id to it) } ?: m }

    // ---- foto inicial por REST ----

    private fun get(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).header("User-Agent", UA).build()).execute().use { r ->
            if (r.isSuccessful) r.body.string() else null
        }
    }.getOrNull()

    private fun snapshot() {
        val list = binance.joinToString(",", "[", "]") { "\"$it\"" }
        get("https://api.binance.com/api/v3/ticker/24hr?symbols=" + java.net.URLEncoder.encode(list, "UTF-8"))?.let { body ->
            runCatching {
                json.parseToJsonElement(body).jsonArray.forEach { e ->
                    val o = e.jsonObject
                    val sym = o.str("symbol") ?: return@forEach
                    val price = o.num("lastPrice") ?: return@forEach
                    put("bn:$sym") { Quote(price, o.num("priceChangePercent"), o.num("openPrice")) }
                }
            }
        }
        for (sym in yahoo) {
            val body = get("https://query1.finance.yahoo.com/v8/finance/chart/" + java.net.URLEncoder.encode(sym, "UTF-8") + "?interval=1d&range=1d") ?: continue
            runCatching {
                val meta = json.parseToJsonElement(body).jsonObject["chart"]!!.jsonObject["result"]!!.jsonArray[0].jsonObject["meta"]!!.jsonObject
                val price = meta.num("regularMarketPrice") ?: return@runCatching
                val prev = meta.num("previousClose") ?: meta.num("chartPreviousClose")
                put("yf:$sym") { old ->
                    // Si el canal en vivo ya mandó algo más nuevo, la foto solo completa el cierre anterior.
                    if (old != null && System.currentTimeMillis() - old.at < 60_000) old.copy(prevClose = prev ?: old.prevClose)
                    else Quote(price, prev?.let { (price - it) / it * 100 }, prev)
                }
            }
        }
    }

    /**
     * Último precio de cada acción (símbolos de Yahoo, ej. AAPL) y su moneda, por REST. Para las cuentas de
     * Acciones: corre aunque la pestaña Mercados no esté a la vista. Los que fallan no vienen en el mapa.
     */
    suspend fun stockPrices(tickers: Collection<String>): Map<String, StockQuote> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        tickers.distinct().mapNotNull { t ->
            runCatching {
                val body = get("https://query1.finance.yahoo.com/v8/finance/chart/" + java.net.URLEncoder.encode(t, "UTF-8") + "?interval=1d&range=1d")!!
                val meta = json.parseToJsonElement(body).jsonObject["chart"]!!.jsonObject["result"]!!.jsonArray[0].jsonObject["meta"]!!.jsonObject
                t to StockQuote(meta.num("regularMarketPrice")!!, meta.num("previousClose") ?: meta.num("chartPreviousClose"),
                    meta.str("currency") ?: "USD", meta.str("longName") ?: meta.str("shortName"))
            }.getOrNull()
        }.toMap()
    }

    /**
     * Precios para el gráfico según el rango (D1, W1, M1, M3, Y1, MAX). Binance: velas; Yahoo: el
     * mismo rango con el intervalo que corresponde. Lista vacía si no hay datos.
     */
    suspend fun history(id: String, span: String = "D1"): List<Double> = kotlinx.coroutines.withContext(Dispatchers.IO) {
        runCatching {
            if (id.startsWith("bn:")) {
                val (iv, n) = when (span) {
                    "W1" -> "2h" to 84; "M1" -> "12h" to 60; "M3" -> "1d" to 90
                    "Y1" -> "1d" to 365; "MAX" -> "1w" to 1000; else -> "15m" to 96
                }
                val body = get("https://api.binance.com/api/v3/klines?interval=$iv&limit=$n&symbol=" + id.removePrefix("bn:")) ?: return@runCatching emptyList()
                json.parseToJsonElement(body).jsonArray.mapNotNull { it.jsonArray.getOrNull(4)?.jsonPrimitive?.contentOrNull?.toDoubleOrNull() }
            } else {
                val (range, iv) = when (span) {
                    "W1" -> "5d" to "30m"; "M1" -> "1mo" to "1h"; "M3" -> "3mo" to "1d"
                    "Y1" -> "1y" to "1d"; "MAX" -> "max" to "1wk"; else -> "1d" to "5m"
                }
                val sym = java.net.URLEncoder.encode(id.removePrefix("yf:"), "UTF-8")
                val body = get("https://query1.finance.yahoo.com/v8/finance/chart/$sym?interval=$iv&range=$range") ?: return@runCatching emptyList()
                val res = json.parseToJsonElement(body).jsonObject["chart"]!!.jsonObject["result"]!!.jsonArray[0].jsonObject
                val close = res["indicators"]!!.jsonObject["quote"]!!.jsonArray[0].jsonObject["close"]!!.jsonArray
                close.mapNotNull { it.jsonPrimitive.doubleOrNull }
            }
        }.getOrDefault(emptyList())
    }

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.num(k: String) = this[k]?.jsonPrimitive?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }

    // ---- canales en vivo ----

    /** Mantiene un websocket abierto: si se corta, reintenta con espera creciente (2 s → 60 s). */
    private suspend fun keep(name: String, open: (WebSocketListener) -> WebSocket) {
        var wait = 2_000L
        while (true) {
            val closed = kotlinx.coroutines.CompletableDeferred<Unit>()
            val ws = open(object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    wait = 2_000L
                    _live.update { it + (name to true) }
                    onOpened(name, webSocket)
                }
                override fun onMessage(webSocket: WebSocket, text: String) = onText(name, text)
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { closed.complete(Unit) }
                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { closed.complete(Unit) }
            })
            synchronized(sockets) { sockets += ws }
            try {
                closed.await()
            } finally {
                synchronized(sockets) { sockets -= ws }
                ws.cancel()
                _live.update { it + (name to false) }
            }
            delay(wait)
            wait = (wait * 2).coerceAtMost(60_000)
        }
    }

    private fun openBinance(l: WebSocketListener): WebSocket {
        val streams = binance.joinToString("/") { it.lowercase() + "@miniTicker" }
        return http.newWebSocket(Request.Builder().url("wss://stream.binance.com:9443/stream?streams=$streams").build(), l)
    }

    private fun openYahoo(l: WebSocketListener): WebSocket =
        http.newWebSocket(Request.Builder().url("wss://streamer.finance.yahoo.com/?version=2").header("User-Agent", UA).build(), l)

    private fun onOpened(name: String, ws: WebSocket) {
        if (name == "yahoo") ws.send("{\"subscribe\":[" + yahoo.joinToString(",") { "\"$it\"" } + "]}")
    }

    private fun onText(name: String, text: String) {
        runCatching {
            val o = json.parseToJsonElement(text).jsonObject
            if (name == "binance") {
                val d = o["data"]?.jsonObject ?: return
                val sym = d.str("s") ?: return
                val close = d.num("c") ?: return
                val open = d.num("o")
                put("bn:$sym") { Quote(close, open?.let { (close - it) / it * 100 }, open) }
            } else {
                val b64 = o.str("message") ?: return
                val p = YahooProto.decode(Base64.decode(b64, Base64.DEFAULT)) ?: return
                val price = p.price?.toDouble()?.takeIf { it.isFinite() } ?: return
                put("yf:${p.id}") { old ->
                    val prev = old?.prevClose ?: p.previousClose?.toDouble()?.takeIf { it > 0 }
                    Quote(price, prev?.let { (price - it) / it * 100 } ?: p.changePercent?.toDouble(), prev)
                }
            }
        }
    }
}

/**
 * Los pocos campos del protobuf `PricingData` de Yahoo, decodificados a mano (igual que
 * `proto.rs` de AlphaMarkets; números de campo del `pricing.proto` de yfinance).
 */
object YahooProto {
    data class Pricing(val id: String, val price: Float?, val changePercent: Float?, val previousClose: Float?)

    fun decode(b: ByteArray): Pricing? {
        var i = 0
        fun varint(): Long? {
            var v = 0L
            var shift = 0
            while (shift < 64) {
                if (i >= b.size) return null
                val byte = b[i++].toInt() and 0xff
                v = v or ((byte and 0x7f).toLong() shl shift)
                if (byte and 0x80 == 0) return v
                shift += 7
            }
            return null
        }
        var id = ""
        var price: Float? = null
        var pct: Float? = null
        var prev: Float? = null
        while (i < b.size) {
            val key = varint() ?: return null
            val field = (key ushr 3).toInt()
            when ((key and 7).toInt()) {
                0 -> varint() ?: return null
                1 -> { i += 8; if (i > b.size) return null }
                2 -> {
                    val len = varint()?.toInt() ?: return null
                    if (len < 0 || i + len > b.size) return null
                    if (field == 1) id = String(b, i, len, Charsets.UTF_8)
                    i += len
                }
                5 -> {
                    if (i + 4 > b.size) return null
                    val bits = (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8) or
                        ((b[i + 2].toInt() and 0xff) shl 16) or ((b[i + 3].toInt() and 0xff) shl 24)
                    val f = java.lang.Float.intBitsToFloat(bits)
                    when (field) { 2 -> price = f; 8 -> pct = f; 16 -> prev = f }
                    i += 4
                }
                else -> return null
            }
        }
        return Pricing(id, price, pct, prev)
    }
}
