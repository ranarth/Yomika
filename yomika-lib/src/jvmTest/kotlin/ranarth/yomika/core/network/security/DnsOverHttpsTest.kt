package ranarth.yomika.core.network.security

import java.net.InetAddress
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class DnsOverHttpsTest {

    private var now = 1_000_000L
    private var config = DohConfig(DohProviderId.Cloudflare)

    private class FakeTransport(
        private val answer: (DohEndpoint) -> List<InetAddress>?,
    ) : DohTransport {
        val endpoints = mutableListOf<DohEndpoint>()

        override fun query(endpoint: DohEndpoint, hostname: String): List<InetAddress>? {
            endpoints += endpoint
            return answer(endpoint)
        }
    }

    private fun resolver(
        transport: DohTransport,
        system: (String) -> List<InetAddress> = { throw UnknownHostException(it) },
    ) = DnsOverHttps(
        config = { config },
        transport = transport,
        systemLookup = system,
        clock = { now },
    )

    private fun addresses(vararg ips: String): List<InetAddress> =
        ips.map { InetAddress.getByName(it) }

    @Test
    fun `selected provider is the only resolver`() {
        var systemCalls = 0
        val transport = FakeTransport { addresses("93.184.216.34") }
        val dns = resolver(transport) {
            systemCalls++
            addresses("203.0.113.10")
        }

        assertEquals("93.184.216.34", dns.lookup("example.com").single().hostAddress)
        assertEquals(0, systemCalls)
        assertEquals(listOf("Cloudflare"), transport.endpoints.map { it.name })
    }

    @Test
    fun `doh failure does not fall back to system`() {
        var systemCalls = 0
        val dns = resolver(FakeTransport { null }) {
            systemCalls++
            addresses("203.0.113.10")
        }

        assertFailsWith<UnknownHostException> { dns.lookup("example.com") }
        assertEquals(0, systemCalls)
    }

    @Test
    fun `off uses system dns`() {
        config = DohConfig(DohProviderId.Off)
        val transport = FakeTransport { error("DoH must not run") }
        val dns = resolver(transport) { addresses("203.0.113.10") }

        assertEquals("203.0.113.10", dns.lookup("example.com").single().hostAddress)
        assertTrue(transport.endpoints.isEmpty())
    }

    @Test
    fun `off system failure is unknown host`() {
        config = DohConfig(DohProviderId.Off)
        val dns = resolver(FakeTransport { error("DoH must not run") }) {
            throw IllegalStateException("resolver died")
        }
        assertFailsWith<UnknownHostException> { dns.lookup("example.com") }
    }

    @Test
    fun `every builtin provider has an https endpoint with bootstrap ips`() {
        for (provider in DohProviderId.entries) {
            if (provider == DohProviderId.Off || provider == DohProviderId.Custom) continue
            val endpoint = dohEndpointFor(DohConfig(provider))
            assertTrue(endpoint != null && endpoint.url.startsWith("https://"), "$provider")
            assertTrue(endpoint.bootstrapIps.isNotEmpty(), "$provider")
            assertTrue(endpoint.host.isNotEmpty(), "$provider")
        }
        assertEquals(
            "https://doh.cleanbrowsing.org/doh/family-filter/",
            dohEndpointFor(DohConfig(DohProviderId.CleanBrowsing))?.url,
        )
        assertEquals(
            "https://doh.opendns.com/dns-query",
            dohEndpointFor(DohConfig(DohProviderId.OpenDns))?.url,
        )
        assertEquals(
            "https://dns.nextdns.io/dns-query",
            dohEndpointFor(DohConfig(DohProviderId.NextDns))?.url,
        )
        assertEquals(
            "https://cloudflare-dns.com/dns-query",
            dohEndpointFor(DohConfig(DohProviderId.Cloudflare))?.url,
        )
        assertEquals(
            "https://dns.google/dns-query",
            dohEndpointFor(DohConfig(DohProviderId.Google))?.url,
        )
        assertEquals(
            "https://dns.adguard-dns.com/dns-query",
            dohEndpointFor(DohConfig(DohProviderId.AdGuard))?.url,
        )
    }

    @Test
    fun `custom provider queries the custom url`() {
        config = DohConfig(DohProviderId.Custom, "https://dns.quad9.net/dns-query")
        val transport = FakeTransport { addresses("93.184.216.34") }
        val dns = resolver(transport)

        dns.lookup("example.com")
        assertEquals("https://dns.quad9.net/dns-query", transport.endpoints.single().url)
        assertEquals("dns.quad9.net", transport.endpoints.single().host)
    }

    @Test
    fun `invalid custom url fails closed`() {
        config = DohConfig(DohProviderId.Custom, "")
        var systemCalls = 0
        val dns = resolver(FakeTransport { error("DoH must not run") }) {
            systemCalls++
            addresses("203.0.113.10")
        }

        assertFailsWith<UnknownHostException> { dns.lookup("example.com") }
        assertEquals(0, systemCalls)
    }

    @Test
    fun `answers are cached per provider and expire`() {
        val transport = FakeTransport { addresses("93.184.216.34") }
        val dns = resolver(transport)

        dns.lookup("example.com")
        dns.lookup("example.com")
        assertEquals(1, transport.endpoints.size)

        config = DohConfig(DohProviderId.Google)
        dns.lookup("example.com")
        assertEquals(listOf("Cloudflare", "Google"), transport.endpoints.map { it.name })

        now += 5 * 60_000L
        dns.lookup("example.com")
        assertEquals(3, transport.endpoints.size)
    }

    @Test
    fun `negative cache short-circuits and retries after ttl`() {
        val transport = FakeTransport { null }
        val dns = resolver(transport)

        assertFailsWith<UnknownHostException> { dns.lookup("dead.example") }
        assertFailsWith<UnknownHostException> { dns.lookup("dead.example") }
        assertEquals(1, transport.endpoints.size)

        now += 60_001L
        assertFailsWith<UnknownHostException> { dns.lookup("dead.example") }
        assertEquals(2, transport.endpoints.size)
    }

    @Test
    fun `ip literals and localhost skip doh`() {
        val transport = FakeTransport { error("DoH must not run") }
        val dns = resolver(transport) { host -> addresses(host) }

        assertEquals("203.0.113.10", dns.lookup("203.0.113.10").single().hostAddress)
        assertTrue(dns.lookup("localhost").any { it.isLoopbackAddress })
        assertTrue(transport.endpoints.isEmpty())
    }

    @Test
    fun `host resolver adapter returns host addresses`() {
        val dns = resolver(FakeTransport { addresses("93.184.216.34") })
        assertEquals(listOf("93.184.216.34"), dns.resolve("example.com"))
    }

    @Test
    fun `wire query encodes an A question`() {
        val query = DohWire.buildQuery("example.com")!!
        assertEquals(
            listOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0),
            query.take(12).map { it.toInt() and 0xFF },
        )
        assertEquals(
            listOf(7) + "example".map { it.code } + listOf(3) +
                "com".map { it.code } + listOf(0, 0, 1, 0, 1),
            query.drop(12).map { it.toInt() and 0xFF },
        )
    }

    @Test
    fun `wire parser keeps A and AAAA answers behind compression pointers`() {
        val body = wireResponse(
            answers = listOf(
                Triple(5, 60, byteArrayOf(0xC0.toByte(), 0x0C)),
                Triple(1, 60, byteArrayOf(93, 184.toByte(), 216.toByte(), 34)),
                Triple(
                    28,
                    60,
                    ByteArray(16) { if (it == 15) 1 else 0 },
                ),
            ),
        )
        assertEquals(
            listOf("93.184.216.34", "0:0:0:0:0:0:0:1"),
            DohWire.parseAnswers(body).map { it.hostAddress },
        )
    }

    @Test
    fun `wire parser rejects nxdomain and malformed bodies`() {
        assertTrue(DohWire.parseAnswers(wireResponse(rcode = 3)).isEmpty())
        assertTrue(DohWire.parseAnswers(byteArrayOf(1, 2, 3)).isEmpty())
        assertTrue(DohWire.parseAnswers(ByteArray(0)).isEmpty())
    }

    private fun wireResponse(
        rcode: Int = 0,
        answers: List<Triple<Int, Int, ByteArray>> = emptyList(),
    ): ByteArray {
        val out = mutableListOf<Byte>()
        fun u16(value: Int) {
            out += (value shr 8).toByte()
            out += value.toByte()
        }
        u16(0)
        u16(0x8180 or rcode)
        u16(1)
        u16(answers.size)
        u16(0)
        u16(0)
        out += 7
        out += "example".toByteArray().toList()
        out += 3
        out += "com".toByteArray().toList()
        out += 0
        u16(1)
        u16(1)
        for ((type, ttl, rdata) in answers) {
            out += 0xC0.toByte()
            out += 0x0C
            u16(type)
            u16(1)
            u16(ttl shr 16)
            u16(ttl and 0xFFFF)
            u16(rdata.size)
            out += rdata.toList()
        }
        return out.toByteArray()
    }
}
