package ranarth.yomika.app.features.tracker.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** How a tracker service signs the user in. */
enum class TrackerAuthKind {
    /** OAuth in the browser, returning via a deep link. */
    BrowserOAuth,

    /** Username/password exchanged once for a token; password never stored. */
    Password,

    /** User pastes a personal access token from the service settings. */
    PersonalToken,
}

/**
 * The nine Mihon tracker services. [id] is the stable storage key;
 * [badge]/[brandColor] are only the service's own badge identity, all
 * other colors follow the active theme.
 */
enum class TrackerService(
    val id: String,
    val displayName: String,
    val badge: String,
    val brandColor: Long,
    val authKind: TrackerAuthKind,
    /** Browser OAuth services whose client id the user may need to supply. */
    val needsClientId: Boolean = false,
    val needsClientSecret: Boolean = false,
    /** Where the user registers an app / creates a token. */
    val registrationUrl: String = "",
    /** Deep-link host for the OAuth return, BrowserOAuth only. */
    val authHost: String = "",
    /**
     * Deep-link scheme for the OAuth return. Comick uses a native
     * reverse-domain scheme; the rest use yomika://.
     */
    val authScheme: String = "yomika",
    /**
     * Path-based OAuth return instead of a host, naming authority
     * omitted: ranarth.yomika.app:/comick-auth (single slash, no host).
     */
    val authPath: String = "",
    /**
     * Alternate host-based return still accepted for compatibility
     * (<legacyAuthScheme>://<legacyAuthHost>), e.g. MAL's
     * reverse-domain redirect.
     */
    val legacyAuthScheme: String = "yomika",
    val legacyAuthHost: String = "",
) {
    MangaBaka(
        "mangabaka", "MangaBaka", "MB", 0xFF2E7D6B,
        TrackerAuthKind.BrowserOAuth,
        needsClientId = true,
        registrationUrl = "https://mangabaka.org/my/apps/new",
        authHost = "mangabaka-auth",
    ),
    MyAnimeList(
        "mal", "MyAnimeList", "MAL", 0xFF2E51A2,
        TrackerAuthKind.BrowserOAuth,
        // Registered redirect (MAL apiconfig + TrackerConnect hint):
        // yomika://myanimelist-auth. The reverse-domain
        // ranarth.yomika.app://myanimelist-auth return is still
        // handled for compatibility.
        authHost = "myanimelist-auth",
        legacyAuthScheme = "ranarth.yomika.app",
        legacyAuthHost = "myanimelist-auth",
    ),
    AniList(
        "anilist", "AniList", "AL", 0xFF02A9FF,
        TrackerAuthKind.BrowserOAuth,
        needsClientId = true,
        registrationUrl = "https://anilist.co/settings/developer",
        authHost = "anilist-auth",
    ),
    Kitsu(
        "kitsu", "Kitsu", "KT", 0xFFF75239,
        TrackerAuthKind.Password,
    ),
    MangaUpdates(
        "mangaupdates", "MangaUpdates", "MU", 0xFFF5A623,
        TrackerAuthKind.Password,
    ),
    Shikimori(
        "shikimori", "Shikimori", "SH", 0xFF4C4C4C,
        TrackerAuthKind.BrowserOAuth,
        needsClientId = true,
        needsClientSecret = true,
        registrationUrl = "https://shikimori.io/oauth/applications",
        authHost = "shikimori-auth",
    ),
    Bangumi(
        "bangumi", "Bangumi", "BG", 0xFFF09199,
        TrackerAuthKind.BrowserOAuth,
        needsClientId = true,
        needsClientSecret = true,
        registrationUrl = "https://bgm.tv/dev/app/create",
        authHost = "bangumi-auth",
    ),
    Hikka(
        "hikka", "Hikka", "HK", 0xFF7B61C9,
        TrackerAuthKind.BrowserOAuth,
        needsClientId = true,
        needsClientSecret = true,
        registrationUrl = "https://hikka.io/settings/applications",
        authHost = "hikka-auth",
    ),
    Comick(
        "comick", "Comick", "CK", 0xFF3E9B4F,
        TrackerAuthKind.BrowserOAuth,
        needsClientId = true,
        registrationUrl = "https://comick.dev/developers/apps",
        authScheme = "ranarth.yomika.app",
        authPath = "/comick-auth",
    ),
    ;

    /** Redirect URI registered with the service for BrowserOAuth. */
    val redirectUri: String
        get() = if (authPath.isNotBlank()) {
            "$authScheme:$authPath"
        } else {
            "$authScheme://$authHost"
        }

    companion object {
        fun fromId(id: String?): TrackerService =
            entries.firstOrNull { it.id == id } ?: MyAnimeList

        fun fromAuthRedirect(
            scheme: String?,
            host: String?,
            path: String?,
        ): TrackerService? = entries.firstOrNull {
            (it.authScheme == scheme &&
                if (it.authPath.isNotBlank()) {
                    it.authPath == path
                } else {
                    it.authHost.isNotBlank() && it.authHost == host
                }) ||
                (scheme == it.legacyAuthScheme &&
                    it.legacyAuthHost.isNotBlank() &&
                    it.legacyAuthHost == host)
        }
    }
}

data class TrackerAccount(
    val username: String = "",
    val connected: Boolean = false,
)

class TrackerException(message: String) : Exception(message)

/**
 * One tracker service client. Search results and entries are the shared
 * models; each client maps its API's status/score/date shapes onto them.
 * Local score is always 0.0-10.0 with one decimal; clients convert to
 * their service scale on sync.
 */
interface TrackerClient {
    val service: TrackerService

    suspend fun search(query: String): List<TrackSearchResult>

    suspend fun updateListStatus(entry: TrackEntry)

    /** Fetches (and stores) the signed-in username; throws if not valid. */
    suspend fun refreshUsername(): String

    /** BrowserOAuth: authorize URL to open, or null if not configured. */
    fun beginLogin(): String? = null

    /** BrowserOAuth: handle the deep-link return. */
    suspend fun handleAuthRedirect(uri: Uri): Result<String> =
        Result.failure(TrackerException("unsupported"))

    /** Password services: exchange credentials for a token, store it. */
    suspend fun loginWithPassword(username: String, password: String): String =
        throw TrackerException("unsupported")

    /** PersonalToken services: validate and store the pasted token. */
    suspend fun loginWithToken(token: String): String =
        throw TrackerException("unsupported")
}

/** Registry filled by each service file; MAL wraps [MalApi]. */
object TrackerClients {
    private val clients = mutableMapOf<TrackerService, TrackerClient>()

    fun register(client: TrackerClient) {
        clients[client.service] = client
    }

    fun client(service: TrackerService): TrackerClient? {
        ensureRegistered()
        return clients[service]
    }

    fun isImplemented(service: TrackerService): Boolean = client(service) != null

    private var registered = false

    private fun ensureRegistered() {
        if (registered) return
        registered = true
        register(MalTrackerClient)
        registerAllTrackerClients()
    }
}

/** Shared HTTP for tracker clients (org.json, no extra dependencies). */
object TrackerHttp {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    const val USER_AGENT = "Yomika (Android manga/novel reader)"

    suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = runCatching {
                    val json = JSONObject(body)
                    json.optString("error_description")
                        .ifBlank { json.optString("error") }
                        .ifBlank { json.optString("message") }
                        .ifBlank { json.optString("detail") }
                }.getOrDefault("")
                throw TrackerException(
                    "HTTP ${response.code}" +
                        if (detail.isBlank()) "" else ": ${detail.take(200)}",
                )
            }
            body
        }
    }

    suspend fun getJson(url: String, headers: Map<String, String> = emptyMap()): JSONObject {
        val builder = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
        headers.forEach { (k, v) -> builder.header(k, v) }
        return JSONObject(execute(builder.build()))
    }

    suspend fun postJson(
        url: String,
        payload: JSONObject,
        headers: Map<String, String> = emptyMap(),
    ): JSONObject {
        val builder = Request.Builder().url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
        headers.forEach { (k, v) -> builder.header(k, v) }
        return JSONObject(execute(builder.build()))
    }

    fun bearer(token: String): Map<String, String> =
        mapOf("Authorization" to "Bearer $token")
}

/**
 * Generic tracker search with the same fallback plan for every service:
 * exact title, then [TrackerSearch.titleFallbacks], then works by the
 * Book Detail author (filtered/ranked where results carry authors).
 */
suspend fun TrackerClient.searchWithFallback(
    title: String,
    author: String,
): TrackerSearchOutcome {
    val exact = search(title.trim().take(TrackerSearch.MAX_QUERY_LENGTH))
    if (exact.isNotEmpty()) {
        return TrackerSearchOutcome(
            TrackerSearch.rankByAuthor(exact, author),
            title.trim(),
        )
    }
    for (query in TrackerSearch.titleFallbacks(title)) {
        val results = runCatching { search(query) }.getOrNull().orEmpty()
        if (results.isNotEmpty()) {
            return TrackerSearchOutcome(
                TrackerSearch.rankByAuthor(results, author),
                query,
            )
        }
    }
    for (authorQuery in TrackerSearch.authorQueries(author)) {
        val raw = runCatching { search(authorQuery) }.getOrNull().orEmpty()
        val candidates = TrackerSearch.authorCandidates(raw, authorQuery, title)
        if (candidates.isNotEmpty()) {
            return TrackerSearchOutcome(candidates, authorQuery, viaAuthor = true)
        }
    }
    return TrackerSearchOutcome(emptyList(), title.trim())
}
