package ranarth.yomika.core.network.security

import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal data class DohEndpoint(
    val name: String,
    val url: String,
    val bootstrapIps: List<String> = emptyList(),
) {
    val host: String
        get() {
            val authority = url.substringAfter("://").substringBefore('/').substringBefore('?')
            return if (authority.startsWith("[")) {
                authority.substringBefore(']').trim('[').lowercase()
            } else {
                authority.substringBefore(':').lowercase()
            }
        }
}

internal val BUILTIN_DOH_ENDPOINTS: Map<DohProviderId, DohEndpoint> = mapOf(
    DohProviderId.CleanBrowsing to DohEndpoint(
        "CleanBrowsing",
        "https://doh.cleanbrowsing.org/doh/family-filter/",
        listOf("185.228.168.168", "185.228.169.168"),
    ),
    DohProviderId.OpenDns to DohEndpoint(
        "OpenDNS",
        "https://doh.opendns.com/dns-query",
        listOf("208.67.222.222", "208.67.220.220"),
    ),
    DohProviderId.NextDns to DohEndpoint(
        "NextDNS",
        "https://dns.nextdns.io/dns-query",
        listOf("45.90.28.0", "45.90.30.0"),
    ),
    DohProviderId.Cloudflare to DohEndpoint(
        "Cloudflare",
        "https://cloudflare-dns.com/dns-query",
        listOf("1.1.1.1", "1.0.0.1"),
    ),
    DohProviderId.Google to DohEndpoint(
        "Google",
        "https://dns.google/dns-query",
        listOf("8.8.8.8", "8.8.4.4"),
    ),
    DohProviderId.AdGuard to DohEndpoint(
        "AdGuard",
        "https://dns.adguard-dns.com/dns-query",
        listOf("94.140.14.14", "94.140.15.15"),
    ),
)

internal fun dohEndpointFor(config: DohConfig): DohEndpoint? = when (config.provider) {
    DohProviderId.Off -> null
    DohProviderId.Custom -> normalizeDohUrl(config.customUrl)?.let { DohEndpoint("Custom", it) }
    else -> BUILTIN_DOH_ENDPOINTS[config.provider]
}

internal fun interface DohTransport {
    fun query(endpoint: DohEndpoint, hostname: String): List<InetAddress>?
}

// The selected provider is the only resolver: a system fallback would let a
// hijacked ISP resolver win again. Off is the explicit system-DNS choice.
internal class DnsOverHttps(
    private val config: () -> DohConfig = { DohConfig() },
    private val transport: DohTransport = OkHttpDohTransport(),
    private val systemLookup: (String) -> List<InetAddress> = { InetAddress.getAllByName(it).toList() },
    private val clock: () -> Long = System::currentTimeMillis,
    private val log: (String) -> Unit = {},
) : Dns, HostResolver {

    private data class CacheEntry(val addresses: List<InetAddress>, val at: Long)

    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val failedAt = ConcurrentHashMap<String, Long>()

    override fun resolve(host: String): List<String> = lookup(host).mapNotNull { it.hostAddress }

    override fun lookup(hostname: String): List<InetAddress> {
        val key = hostname.lowercase().removeSuffix(".")
        val current = config()
        if (current.provider == DohProviderId.Off) return systemAddresses(key)
        // Literals and localhost need no DNS query; SafeDns still gates them.
        if (key == "localhost" || SsrfAddressClassifier.isIpLiteral(key)) {
            return systemAddresses(key)
        }
        val endpoint = dohEndpointFor(current)
            ?: throw UnknownHostException("Invalid custom DoH URL")
        val cacheKey = endpoint.url + "|" + key
        val now = clock()

        failedAt[cacheKey]?.let { ts ->
            if (now - ts < NEGATIVE_TTL_MS) {
                log("event=dns_negative host=$key provider=${endpoint.name}")
                throw UnknownHostException(
                    "Unable to resolve host \"$hostname\": failed recently (negative cache)",
                )
            }
            failedAt.remove(cacheKey)
        }
        cache[cacheKey]?.let { entry ->
            if (now - entry.at < CACHE_TTL_MS) {
                log("event=dns_cache host=$key provider=${endpoint.name}")
                return entry.addresses
            }
            cache.remove(cacheKey)
        }

        val addresses = try {
            transport.query(endpoint, key)
        } catch (e: Exception) {
            null
        }
        if (!addresses.isNullOrEmpty()) {
            cache[cacheKey] = CacheEntry(addresses, clock())
            failedAt.remove(cacheKey)
            log("event=dns_doh host=$key provider=${endpoint.name}")
            return addresses
        }
        failedAt[cacheKey] = clock()
        trimNegative()
        log("event=dns_doh_failed host=$key provider=${endpoint.name}")
        throw UnknownHostException(
            "Unable to resolve host \"$hostname\": ${endpoint.name} DoH failed",
        )
    }

    private fun systemAddresses(key: String): List<InetAddress> = try {
        systemLookup(key).ifEmpty { throw UnknownHostException(key) }
    } catch (e: UnknownHostException) {
        throw e
    } catch (e: Exception) {
        throw UnknownHostException(key).initCause(e)
    }

    private fun trimNegative() {
        if (failedAt.size < NEGATIVE_MAX_SIZE) return
        val now = clock()
        failedAt.entries.removeIf { now - it.value >= NEGATIVE_TTL_MS }
    }

    private companion object {
        const val CACHE_TTL_MS = 5 * 60_000L
        const val NEGATIVE_TTL_MS = 60_000L
        const val NEGATIVE_MAX_SIZE = 256
    }
}

fun createDohHostResolver(
    config: () -> DohConfig = { DohConfig() },
    log: (String) -> Unit = {},
): HostResolver = DnsOverHttps(config = config, log = log)

// RFC 8484 wire format: every listed provider answers it, while the JSON API
// is missing or on a different path for several of them.
internal object DohWire {
    fun buildQuery(hostname: String, qtype: Int = 1): ByteArray? {
        val labels = hostname.removeSuffix(".").split('.')
        if (labels.any { label ->
                label.isEmpty() || label.length > 63 || label.any { it.code > 127 }
            }
        ) {
            return null
        }
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0, 0, 0x01, 0x00, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in labels) {
            val bytes = label.toByteArray(Charsets.US_ASCII)
            if (bytes.size != label.length) return null
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        out.write(byteArrayOf((qtype shr 8).toByte(), qtype.toByte(), 0, 1))
        return out.toByteArray()
    }

    fun parseAnswers(body: ByteArray): List<InetAddress> {
        if (body.size < 12) return emptyList()
        fun u16(at: Int): Int =
            if (at + 1 >= body.size) -1 else ((body[at].toInt() and 0xFF) shl 8) or
                (body[at + 1].toInt() and 0xFF)
        val flags = u16(2)
        if (flags and 0x8000 == 0 || flags and 0x000F != 0) return emptyList()
        var pos = 12
        repeat(u16(4)) {
            pos = skipName(body, pos) ?: return emptyList()
            pos += 4
            if (pos > body.size) return emptyList()
        }
        val result = mutableListOf<InetAddress>()
        repeat(u16(6)) {
            pos = skipName(body, pos) ?: return result
            if (pos + 10 > body.size) return result
            val type = u16(pos)
            val rdLength = u16(pos + 8)
            val rdata = pos + 10
            if (rdata + rdLength > body.size) return result
            if ((type == 1 && rdLength == 4) || (type == 28 && rdLength == 16)) {
                result += InetAddress.getByAddress(body.copyOfRange(rdata, rdata + rdLength))
            }
            pos = rdata + rdLength
        }
        return result
    }

    private fun skipName(body: ByteArray, start: Int): Int? {
        var pos = start
        while (true) {
            if (pos >= body.size) return null
            val length = body[pos].toInt() and 0xFF
            when {
                length == 0 -> return pos + 1
                length and 0xC0 == 0xC0 -> return if (pos + 1 < body.size) pos + 2 else null
                length and 0xC0 != 0 -> return null
                else -> pos += 1 + length
            }
        }
    }
}

internal class OkHttpDohTransport : DohTransport {

    override fun query(endpoint: DohEndpoint, hostname: String): List<InetAddress>? {
        val body = DohWire.buildQuery(hostname, 1) ?: return null
        val request = Request.Builder()
            .url(endpoint.url)
            .header("Accept", MEDIA_TYPE)
            .post(body.toRequestBody(MEDIA_TYPE.toMediaType()))
            .build()
        val useBootstrap = endpoint.host in bootstrapHosts &&
            endpoint.host !in bootstrapFailed
        val addresses = if (useBootstrap) {
            execute(bootstrapClient, request) ?: run {
                bootstrapFailed += endpoint.host
                execute(systemClient, request)
            }
        } else {
            execute(systemClient, request)
        }
        return addresses?.ifEmpty { null }
    }

    private fun execute(client: OkHttpClient, request: Request): List<InetAddress>? = try {
        client.newCall(request).execute().use { response ->
            // Empty is a valid no-records answer; null is a transport failure
            // and is what triggers the system-DNS retry for the endpoint host.
            if (!response.isSuccessful) null else DohWire.parseAnswers(response.body.bytes())
        }
    } catch (e: Exception) {
        null
    }

    private companion object {
        const val MEDIA_TYPE = "application/dns-message"
        const val TIMEOUT_SECONDS = 3L
        val bootstrapFailed = ConcurrentHashMap.newKeySet<String>()

        val bootstrapHosts: Map<String, List<InetAddress>> =
            BUILTIN_DOH_ENDPOINTS.values.associate { endpoint ->
                endpoint.host to endpoint.bootstrapIps.map { InetAddress.getByName(it) }
            }

        val bootstrapClient: OkHttpClient = client(
            object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    bootstrapHosts[hostname.lowercase()] ?: Dns.SYSTEM.lookup(hostname)
            },
        )
        val systemClient: OkHttpClient = client(Dns.SYSTEM)

        fun client(dns: Dns): OkHttpClient = OkHttpClient.Builder()
            .dns(dns)
            .connectTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .readTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .callTimeout(TIMEOUT_SECONDS, TimeUnit.SECONDS)
            .build()
    }
}
