package io.github.missingus3r.alphasavings.data

import com.mongodb.spi.dns.DnsClient
import com.mongodb.spi.dns.DnsException
import org.xbill.DNS.ExtendedResolver
import org.xbill.DNS.Lookup
import org.xbill.DNS.SRVRecord
import org.xbill.DNS.SimpleResolver
import org.xbill.DNS.TXTRecord
import org.xbill.DNS.Type
import java.time.Duration

/**
 * Resuelve los registros SRV/TXT de `mongodb+srv://` con dnsjava. El driver
 * usa JNDI por defecto, que en Android no existe; además apunta a DNS públicos
 * como hace `finances/mongo.js` del desktop cuando el resolver local no sirve.
 *
 * Devuelve el texto de cada registro en el formato que da JNDI y espera el
 * driver: SRV como "prioridad peso puerto destino.", TXT como el texto ya
 * unido y sin comillas.
 */
class DnsJavaClient(
    servers: List<String> = listOf("8.8.8.8", "1.1.1.1"),
    timeout: Duration = Duration.ofSeconds(5),
) : DnsClient {

    private val resolver = ExtendedResolver(servers.map { SimpleResolver(it) }.toTypedArray()).apply {
        this.timeout = timeout
    }

    override fun getResourceRecordData(name: String, type: String): List<String> {
        val t = Type.value(type)
        if (t < 0) throw DnsException("tipo DNS desconocido: $type", null)
        val lookup = Lookup(name, t).apply {
            setResolver(resolver)
            setCache(null)
        }
        val records = lookup.run()
        return when (lookup.result) {
            Lookup.SUCCESSFUL -> records.orEmpty().mapNotNull { r ->
                when (r) {
                    is SRVRecord -> "${r.priority} ${r.weight} ${r.port} ${r.target}"
                    is TXTRecord -> r.strings.joinToString("")
                    else -> null
                }
            }
            Lookup.HOST_NOT_FOUND, Lookup.TYPE_NOT_FOUND -> emptyList()
            else -> throw DnsException("DNS $type $name: ${lookup.errorString}", null)
        }
    }
}
