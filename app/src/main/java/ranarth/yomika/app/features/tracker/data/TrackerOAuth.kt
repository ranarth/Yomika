package ranarth.yomika.app.features.tracker.data

import android.net.Uri
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Credentials
import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.util.Base64

/**
 * Shared OAuth2 authorization-code flow for tracker services: PKCE S256
 * where the service requires it, optional client-secret (form or HTTP
 * Basic), rotating refresh tokens serialized per service.
 */
object TrackerOAuth {
    private val refreshMutexes = mutableMapOf<TrackerService, Mutex>()

    private fun mutex(service: TrackerService): Mutex =
        synchronized(refreshMutexes) { refreshMutexes.getOrPut(service) { Mutex() } }

    fun pkceChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        // java.util.Base64, not android.util.Base64: the Android stub
        // returns null in unit tests (NPE) and this needs no Android.
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    /**
     * Builds the authorize URL, stashing verifier+state for the return.
     * Returns null when no client id is configured yet.
     */
    fun beginLogin(
        service: TrackerService,
        authorizeUrl: String,
        params: Map<String, String> = emptyMap(),
        pkce: Boolean = true,
    ): String? {
        val clientId = TrackerStore.clientIdFor(service)
        if (clientId.isBlank()) return null
        val verifier = TrackerStore.randomToken(64)
        val state = TrackerStore.randomToken(24)
        TrackerStore.savePendingAuth(service, verifier, state)
        val query = linkedMapOf(
            "response_type" to "code",
            "client_id" to clientId,
            "redirect_uri" to service.redirectUri,
            "state" to state,
        )
        if (pkce) {
            query["code_challenge"] = pkceChallenge(verifier)
            query["code_challenge_method"] = "S256"
        }
        query.putAll(params)
        return oauthAuthorizeUrl(authorizeUrl, query)
    }

    data class Tokens(val access: String, val refresh: String, val scope: String)

    suspend fun exchangeCode(
        service: TrackerService,
        uri: Uri,
        tokenUrl: String,
        extraForm: Map<String, String> = emptyMap(),
        secretBasic: Boolean = false,
        pkce: Boolean = true,
    ): Tokens {
        val code = uri.getQueryParameter("code")
            ?: throw TrackerException(uri.getQueryParameter("error") ?: "missing code")
        val verifier = TrackerStore.pendingAuth(service, uri.getQueryParameter("state"))
            ?: throw TrackerException("state mismatch")
        val form = FormBody.Builder()
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", service.redirectUri)
        if (!secretBasic) form.add("client_id", TrackerStore.clientIdFor(service))
        if (pkce) form.add("code_verifier", verifier)
        if (service.needsClientSecret && !secretBasic) {
            form.add("client_secret", TrackerStore.clientSecretFor(service))
        }
        extraForm.forEach { (k, v) -> form.add(k, v) }
        return tokenRequest(service, tokenUrl, form.build(), secretBasic)
    }

    suspend fun refresh(
        service: TrackerService,
        tokenUrl: String,
        extraForm: Map<String, String> = emptyMap(),
        secretBasic: Boolean = false,
    ): String = mutex(service).withLock {
        val refresh = TrackerStore.refreshToken(service)
        if (refresh.isBlank()) throw TrackerException("not connected")
        val form = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", refresh)
        if (!secretBasic) form.add("client_id", TrackerStore.clientIdFor(service))
        if (service.needsClientSecret && !secretBasic) {
            form.add("client_secret", TrackerStore.clientSecretFor(service))
        }
        extraForm.forEach { (k, v) -> form.add(k, v) }
        val tokens = tokenRequest(service, tokenUrl, form.build(), secretBasic)
        TrackerStore.saveTokens(
            tokens.access,
            tokens.refresh.ifBlank { refresh },
            TrackerStore.state.value.account(service).username,
            service,
        )
        tokens.access
    }

    private suspend fun tokenRequest(
        service: TrackerService,
        tokenUrl: String,
        form: FormBody,
        secretBasic: Boolean,
    ): Tokens {
        val builder = Request.Builder().url(tokenUrl)
            .header("User-Agent", TrackerHttp.USER_AGENT)
            .header("Accept", "application/json")
            .post(form)
        if (secretBasic) {
            builder.header(
                "Authorization",
                Credentials.basic(
                    TrackerStore.clientIdFor(service),
                    TrackerStore.clientSecretFor(service),
                ),
            )
        }
        val json = JSONObject(TrackerHttp.execute(builder.build()))
        val access = json.optString("access_token")
        if (access.isBlank()) throw TrackerException("no access token in response")
        return Tokens(
            access = access,
            refresh = json.optString("refresh_token"),
            scope = json.optString("scope"),
        )
    }

    /**
     * Runs [build] with the stored access token; on HTTP 401 refreshes
     * once (serialized) and retries. [refreshToken] performs the actual
     * refresh for services with a refresh grant; null means no refresh.
     */
    suspend fun authed(
        service: TrackerService,
        refreshToken: (suspend () -> String)?,
        build: (String) -> Request,
    ): String {
        val token = TrackerStore.accessToken(service)
        if (token.isBlank()) throw TrackerException("not connected")
        return try {
            TrackerHttp.execute(build(token))
        } catch (e: TrackerException) {
            if (refreshToken != null && e.message?.startsWith("HTTP 401") == true) {
                TrackerHttp.execute(build(refreshToken()))
            } else {
                throw e
            }
        }
    }

    fun request(url: String, token: String): Request.Builder =
        Request.Builder().url(url)
            .header("User-Agent", TrackerHttp.USER_AGENT)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")
}

/**
 * Pure authorize-URL builder shared by every tracker OAuth flow.
 * Each value is percent-encoded exactly once (RFC 3986 unreserved
 * characters pass through), so redirect URIs, scopes and the
 * base64url PKCE challenge/state never get double-encoded or carry
 * characters Android would encode differently (the MAL 400 bug).
 */
internal fun oauthAuthorizeUrl(base: String, params: Map<String, String>): String =
    params.entries.joinToString("&", prefix = "$base?") { (k, v) ->
        "${percentEncode(k)}=${percentEncode(v)}"
    }

private fun percentEncode(value: String): String = buildString {
    value.toByteArray(Charsets.UTF_8).forEach { byte ->
        val c = byte.toInt().toChar()
        if (c in 'A'..'Z' || c in 'a'..'z' || c in '0'..'9' ||
            c == '-' || c == '.' || c == '_' || c == '~'
        ) {
            append(c)
        } else {
            append('%').append("%02X".format(byte.toInt() and 0xFF))
        }
    }
}
