package ranarth.yomika.app.features.tracker

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import ranarth.yomika.app.features.tracker.data.TrackerOAuth
import ranarth.yomika.app.features.tracker.data.TrackerStore
import ranarth.yomika.app.features.tracker.data.oauthAuthorizeUrl

/**
 * Every tracker authorize URL must percent-encode each value exactly
 * once and never carry '.'/'~' tokens (the MAL 400 encoding bug).
 */
class TrackerOAuthUrlTest {

    @Test
    fun `redirect uri encoded exactly once for every service shape`() {
        val redirects = listOf(
            "yomika://mangabaka-auth",
            "yomika://shikimori-auth",
            "yomika://bangumi-auth",
            "ranarth.yomika.app:/comick-auth",
        )
        redirects.forEach { redirect ->
            val url = oauthAuthorizeUrl(
                "https://example.com/authorize",
                linkedMapOf("redirect_uri" to redirect, "state" to "aB-_12"),
            )
            assertFalse(url.contains("%25")) // no double encoding
            assertFalse(url.contains("~"))
        }
        assertEquals(
            "https://example.com/authorize" +
                "?redirect_uri=ranarth.yomika.app%3A%2Fcomick-auth&state=aB-_12",
            oauthAuthorizeUrl(
                "https://example.com/authorize",
                linkedMapOf(
                    "redirect_uri" to "ranarth.yomika.app:/comick-auth",
                    "state" to "aB-_12",
                ),
            ),
        )
    }

    @Test
    fun `scope and resource values encoded once`() {
        assertEquals(
            "https://hikka.io/oauth?reference=ref1" +
                "&scope=readlist%2Cread%3Auser-details",
            oauthAuthorizeUrl(
                "https://hikka.io/oauth",
                linkedMapOf(
                    "reference" to "ref1",
                    "scope" to "readlist,read:user-details",
                ),
            ),
        )
    }

    @Test
    fun `pkce challenge is base64url without padding or tilde`() {
        repeat(50) {
            val challenge = TrackerOAuth.pkceChallenge(TrackerStore.randomToken(64))
            assertFalse(challenge.any { it == '.' || it == '~' || it == '=' || it == '+' || it == '/' })
        }
    }
}
