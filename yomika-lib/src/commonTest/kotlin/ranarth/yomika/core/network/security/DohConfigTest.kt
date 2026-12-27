package ranarth.yomika.core.network.security

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DohConfigTest {

    @Test
    fun providerOrderAndDefault() {
        assertEquals(
            listOf(
                DohProviderId.CleanBrowsing,
                DohProviderId.OpenDns,
                DohProviderId.NextDns,
                DohProviderId.Cloudflare,
                DohProviderId.Google,
                DohProviderId.AdGuard,
                DohProviderId.Off,
                DohProviderId.Custom,
            ),
            DohProviderId.entries,
        )
        assertEquals(DohProviderId.Cloudflare, DohConfig().provider)
    }

    @Test
    fun persistedProviderRoundTripsAndUnknownFallsBack() {
        assertEquals(
            DohConfig(DohProviderId.Custom, "https://dns.quad9.net/dns-query"),
            DohConfig.fromPersisted("Custom", "https://dns.quad9.net/dns-query"),
        )
        assertEquals(DohProviderId.Cloudflare, DohConfig.fromPersisted("nope", null).provider)
        assertEquals(DohProviderId.Cloudflare, DohConfig.fromPersisted(null, null).provider)
    }

    @Test
    fun validCustomUrls() {
        for (url in listOf(
            "https://dns.quad9.net/dns-query",
            "https://dns.nextdns.io/abc123",
            "https://doh.cleanbrowsing.org/doh/family-filter/",
            "https://dns.example.com:8443/dns-query",
            "https://1.1.1.1/dns-query",
            "  https://dns.google/dns-query  ",
        )) {
            assertTrue(isValidDohUrl(url), url)
        }
        assertEquals(
            "https://dns.google/dns-query",
            normalizeDohUrl("  https://dns.google/dns-query  "),
        )
    }

    @Test
    fun invalidCustomUrls() {
        for (url in listOf(
            "",
            "   ",
            "dns.quad9.net/dns-query",
            "http://dns.quad9.net/dns-query",
            "https://",
            "https://dns query.example.com/dns-query",
            "https://user:pass@dns.example.com/dns-query",
            "https://dns.example.com/dns-query#frag",
            "https://example/dns-query",
            "https://-bad.example.com/dns-query",
            "https://dns.example.com:notaport/dns-query",
            "https://dns.example.com:99999/dns-query",
        )) {
            assertFalse(isValidDohUrl(url), url)
            assertNull(normalizeDohUrl(url), url)
        }
    }
}
