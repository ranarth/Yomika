package ranarth.yomika.app.features.tracker.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import ranarth.yomika.app.BuildConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import kotlin.math.round
import kotlin.math.roundToInt

enum class TrackStatus(val malValue: String) {
    Reading("reading"),
    PlanToRead("plan_to_read"),
    Complete("completed"),
    ;

    companion object {
        fun fromMal(value: String?): TrackStatus =
            entries.firstOrNull { it.malValue == value } ?: Reading
    }
}

data class TrackEntry(
    val bookUrl: String,
    val service: TrackerService = TrackerService.MyAnimeList,
    /** Service-side id (numeric for most, slug/uuid for some). */
    val remoteId: String,
    val remoteTitle: String,
    val status: TrackStatus = TrackStatus.Reading,
    val chapter: Int = 0,
    // Local score may be decimal (e.g. 8.5); MAL only accepts integers,
    // see TrackerScore.malInt for the sync conversion.
    val score: Double = 0.0,
    val startDate: String = "",
    val finishDate: String = "",
) {
    /** Storage key: one entry per book per service. */
    val key: String get() = "${service.id}|$bookUrl"
}

data class TrackSearchResult(
    val id: String,
    val title: String,
    val pictureUrl: String?,
    val mediaType: String,
    val publishingStatus: String,
    val mean: Double?,
    val synopsis: String,
    val authors: String,
    val startDate: String,
    val listStatus: TrackStatus?,
    val listChapter: Int,
    val listScore: Double,
    val listStartDate: String,
    val listFinishDate: String,
)

/**
 * Decimal tracker scores (0.0-10.0, one decimal place) kept locally.
 * MyAnimeList API v2 only accepts an integer score, so syncing sends the
 * nearest integer ([malInt]) while the local entry keeps the decimal
 * value; [mergeRemote] stops a later MAL refresh (which reports that
 * rounded integer) from overwriting the local decimal.
 */
object TrackerScore {
    fun normalize(value: Double): Double =
        if (value.isNaN()) 0.0 else round(value.coerceIn(0.0, 10.0) * 10) / 10

    /** Parses user input accepting '.' or ',' as the decimal separator. */
    fun parse(text: String): Double =
        normalize(text.trim().replace(',', '.').toDoubleOrNull() ?: 0.0)

    /** Filters keystrokes to a valid partial score: digits, one separator,
     *  at most one decimal digit, never above 10. */
    fun sanitizeInput(input: String): String {
        val cleaned = buildString {
            var separatorSeen = false
            for (ch in input) {
                when {
                    ch.isDigit() -> append(ch)
                    (ch == '.' || ch == ',') && !separatorSeen -> {
                        separatorSeen = true
                        append('.')
                    }
                }
            }
        }
        val parts = cleaned.split('.', limit = 2)
        val whole = parts[0].trimStart('0').ifEmpty {
            if (parts[0].isEmpty()) "" else "0"
        }.take(2)
        val fraction = parts.getOrNull(1)?.take(1).orEmpty()
        val hasSeparator = cleaned.contains('.')
        val candidate = when {
            whole.isEmpty() && hasSeparator -> "0.$fraction"
            hasSeparator -> "$whole.$fraction"
            else -> whole
        }
        // Reject/clamp anything above 10 (e.g. "11", "10.5") while typing.
        val value = candidate.toDoubleOrNull() ?: return candidate
        return if (value > 10.0) "10" else candidate
    }

    /** 8.5 -> "8.5", 8.0 -> "8". */
    fun format(value: Double): String {
        val normalized = normalize(value)
        return if (normalized % 1.0 == 0.0) {
            normalized.toInt().toString()
        } else {
            "%.1f".format(java.util.Locale.US, normalized)
        }
    }

    /** Score sent to MAL: nearest integer, e.g. 8.5 -> 9, 8.4 -> 8. */
    fun malInt(value: Double): Int = normalize(value).roundToInt().coerceIn(0, 10)

    /**
     * Score to keep after MAL reports [remote] (always an integer): if the
     * remote value is just our local decimal rounded for MAL, keep the
     * decimal; a genuinely different remote value wins.
     */
    fun mergeRemote(local: Double, remote: Double): Double {
        val remoteNormalized = normalize(remote)
        return if (local > 0 && malInt(local) == malInt(remoteNormalized)) {
            normalize(local)
        } else {
            remoteNormalized
        }
    }
}

data class TrackerState(
    val accounts: Map<TrackerService, TrackerAccount> = emptyMap(),
    val updateAfterReading: Boolean = true,
    val updateWhenMarkedRead: Boolean = true,
    /** Keyed by [TrackEntry.key] (service + book). */
    val entries: Map<String, TrackEntry> = emptyMap(),
    val lastError: String = "",
) {
    fun account(service: TrackerService): TrackerAccount =
        accounts[service] ?: TrackerAccount()

    fun entryFor(bookUrl: String, service: TrackerService): TrackEntry? =
        entries["${service.id}|$bookUrl"]

    fun entriesForBook(bookUrl: String): List<TrackEntry> =
        entries.values.filter { it.bookUrl == bookUrl }

    val connectedCount: Int get() = accounts.values.count { it.connected }

    // MyAnimeList convenience for existing surfaces.
    val username: String get() = account(TrackerService.MyAnimeList).username
    val connected: Boolean get() = account(TrackerService.MyAnimeList).connected
}

/**
 * MyAnimeList tracker (Mihon-style flow, Yomika implementation).
 *
 * Auth is OAuth2 + PKCE (MAL only supports the `plain` challenge method)
 * against a registered MAL API application, exactly like Mihon: the app
 * ships its own client id, there is no client secret. The registered
 * Yomika client id is the build default (BuildConfig.MAL_CLIENT_ID) and
 * can be overridden via the `MAL_CLIENT_ID` gradle property / env.
 * Tokens live in a dedicated prefs file
 * that backup never touches.
 */
object TrackerStore {
    const val REDIRECT_URI = "yomika://myanimelist-auth"

    private var prefs: SharedPreferences? = null
    private val _state = MutableStateFlow(TrackerState())
    val state: StateFlow<TrackerState> = _state.asStateFlow()

    val clientId: String get() = BuildConfig.MAL_CLIENT_ID.trim()
    val clientIdConfigured: Boolean get() = clientId.isNotEmpty()

    fun init(context: Context) {
        if (prefs != null) return
        val p = context.applicationContext
            .getSharedPreferences("yomika_tracker", Context.MODE_PRIVATE)
        prefs = p
        _state.value = TrackerState(
            accounts = TrackerService.entries.associateWith { service ->
                TrackerAccount(
                    username = p.getString(usernameKey(service), "").orEmpty(),
                    connected = !p.getString(accessKey(service), "").isNullOrBlank(),
                )
            },
            updateAfterReading = p.getBoolean(KEY_AFTER_READING, true),
            updateWhenMarkedRead = p.getBoolean(KEY_WHEN_MARKED, true),
            entries = decodeEntries(p.getString(KEY_ENTRIES, "").orEmpty()),
        )
    }

    private fun update(transform: (TrackerState) -> TrackerState) {
        _state.value = transform(_state.value)
    }

    fun setUpdateAfterReading(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_AFTER_READING, value)?.apply()
        update { it.copy(updateAfterReading = value) }
    }

    fun setUpdateWhenMarkedRead(value: Boolean) {
        prefs?.edit()?.putBoolean(KEY_WHEN_MARKED, value)?.apply()
        update { it.copy(updateWhenMarkedRead = value) }
    }

    fun entryFor(bookUrl: String, service: TrackerService): TrackEntry? =
        _state.value.entryFor(bookUrl, service)

    fun saveEntry(entry: TrackEntry) {
        val entries = _state.value.entries + (entry.key to entry)
        prefs?.edit()?.putString(KEY_ENTRIES, encodeEntries(entries))?.apply()
        update { it.copy(entries = entries) }
    }

    fun removeEntry(bookUrl: String, service: TrackerService) {
        val entries = _state.value.entries - "${service.id}|$bookUrl"
        prefs?.edit()?.putString(KEY_ENTRIES, encodeEntries(entries))?.apply()
        update { it.copy(entries = entries) }
    }

    fun disconnect(service: TrackerService = TrackerService.MyAnimeList) {
        prefs?.edit()
            ?.remove(accessKey(service))?.remove(refreshKey(service))
            ?.remove(usernameKey(service))
            ?.remove(verifierKey(service))?.remove(stateKey(service))
            ?.apply()
        update {
            it.copy(
                accounts = it.accounts + (service to TrackerAccount()),
                lastError = "",
            )
        }
    }

    internal fun accessToken(
        service: TrackerService = TrackerService.MyAnimeList,
    ): String = prefs?.getString(accessKey(service), "").orEmpty()

    internal fun refreshToken(
        service: TrackerService = TrackerService.MyAnimeList,
    ): String = prefs?.getString(refreshKey(service), "").orEmpty()

    internal fun saveTokens(
        access: String,
        refresh: String,
        username: String,
        service: TrackerService = TrackerService.MyAnimeList,
    ) {
        prefs?.edit()
            ?.putString(accessKey(service), access)
            ?.putString(refreshKey(service), refresh)
            ?.putString(usernameKey(service), username)
            ?.remove(verifierKey(service))?.remove(stateKey(service))
            ?.apply()
        update {
            it.copy(
                accounts = it.accounts + (service to TrackerAccount(username, true)),
                lastError = "",
            )
        }
    }

    /** User-supplied OAuth client id/secret (never in backup). */
    internal fun clientIdFor(service: TrackerService): String =
        prefs?.getString("${service.id}_client_id", "").orEmpty()
            .ifBlank { buildClientId(service) }

    internal fun clientSecretFor(service: TrackerService): String =
        prefs?.getString("${service.id}_client_secret", "").orEmpty()
            .ifBlank { buildClientSecret(service) }

    fun saveClientConfig(service: TrackerService, clientId: String, secret: String) {
        prefs?.edit()
            ?.putString("${service.id}_client_id", clientId.trim())
            ?.putString("${service.id}_client_secret", secret.trim())
            ?.apply()
    }

    fun hasClientConfig(service: TrackerService): Boolean =
        clientIdFor(service).isNotBlank() &&
            (!service.needsClientSecret || clientSecretFor(service).isNotBlank())

    private fun buildClientId(service: TrackerService): String = when (service) {
        TrackerService.MyAnimeList -> clientId
        TrackerService.AniList -> BuildConfig.ANILIST_CLIENT_ID.trim()
        TrackerService.Shikimori -> BuildConfig.SHIKIMORI_CLIENT_ID.trim()
        TrackerService.Bangumi -> BuildConfig.BANGUMI_CLIENT_ID.trim()
        TrackerService.Hikka -> BuildConfig.HIKKA_CLIENT_ID.trim()
        TrackerService.Comick -> BuildConfig.COMICK_CLIENT_ID.trim()
        TrackerService.MangaBaka -> BuildConfig.MANGABAKA_CLIENT_ID.trim()
        else -> ""
    }

    private fun buildClientSecret(service: TrackerService): String = when (service) {
        TrackerService.Shikimori -> BuildConfig.SHIKIMORI_CLIENT_SECRET.trim()
        TrackerService.Bangumi -> BuildConfig.BANGUMI_CLIENT_SECRET.trim()
        TrackerService.Hikka -> BuildConfig.HIKKA_CLIENT_SECRET.trim()
        TrackerService.Comick -> BuildConfig.COMICK_CLIENT_SECRET.trim()
        else -> ""
    }

    // MAL keeps its original key names so existing logins survive.
    private fun accessKey(service: TrackerService) = "${service.id}_access_token"
    private fun refreshKey(service: TrackerService) = "${service.id}_refresh_token"
    private fun usernameKey(service: TrackerService) = "${service.id}_username"
    private fun verifierKey(service: TrackerService) = "${service.id}_code_verifier"
    private fun stateKey(service: TrackerService) = "${service.id}_oauth_state"

    internal fun savePendingAuth(service: TrackerService, verifier: String, state: String) {
        // commit(), not apply(): the browser takes over next and Android
        // may kill our process before an async apply() reaches disk,
        // which would lose the verifier and fail the return.
        prefs?.edit()
            ?.putString(verifierKey(service), verifier)
            ?.putString(stateKey(service), state)
            ?.commit()
    }

    internal fun pendingAuth(service: TrackerService, state: String?): String? {
        val savedState = prefs?.getString(stateKey(service), "").orEmpty()
        if (savedState.isNotBlank() && savedState != state) return null
        return prefs?.getString(verifierKey(service), "")?.takeIf { it.isNotBlank() }
    }

    internal fun saveError(message: String) = update { it.copy(lastError = message) }

    /** Builds the authorize URL and stashes the verifier for the return. */
    fun beginLogin(): String? {
        if (!clientIdConfigured) return null
        val verifier = generateCodeVerifier()
        // No state: Mihon's MAL login sends none, and the stored
        // verifier is the proof the return belongs to this login.
        savePendingAuth(TrackerService.MyAnimeList, verifier, "")
        // Send the plain PKCE method and the registered redirect URI
        // explicitly so MAL knows where to return after Allow. The
        // token exchange below repeats the same redirect_uri.
        return Uri.parse("https://myanimelist.net/v1/oauth2/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("code_challenge", verifier)
            .appendQueryParameter("code_challenge_method", "plain")
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", "yomika://myanimelist-auth")
            .build().toString()
    }

    /**
     * Mihon's PkceUtil.generateCodeVerifier: 50 secure-random bytes,
     * base64url without padding (67 chars, alphabet A-Za-z0-9-_).
     * MAL only supports the plain challenge, so challenge == verifier.
     */
    internal fun generateCodeVerifier(): String {
        val bytes = ByteArray(50)
        SecureRandom().nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    internal fun pendingVerifier(state: String?): String? =
        pendingAuth(TrackerService.MyAnimeList, state)

    internal fun randomToken(length: Int): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
        val random = SecureRandom()
        return buildString(length) {
            repeat(length) { append(alphabet[random.nextInt(alphabet.length)]) }
        }
    }

    private fun encodeEntries(entries: Map<String, TrackEntry>): String {
        val array = JSONArray()
        entries.values.forEach { e ->
            array.put(
                JSONObject()
                    .put("bookUrl", e.bookUrl).put("service", e.service.id)
                    .put("remoteId", e.remoteId)
                    .put("remoteTitle", e.remoteTitle)
                    .put("status", e.status.malValue)
                    .put("chapter", e.chapter).put("score", e.score)
                    .put("startDate", e.startDate).put("finishDate", e.finishDate),
            )
        }
        return array.toString()
    }

    private fun decodeEntries(raw: String): Map<String, TrackEntry> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val array = JSONArray(raw)
            buildMap {
                for (i in 0 until array.length()) {
                    val o = array.getJSONObject(i)
                    val entry = TrackEntry(
                        bookUrl = o.optString("bookUrl"),
                        // Legacy entries have no service: they are MAL.
                        service = TrackerService.fromId(o.optString("service")),
                        remoteId = o.optString("remoteId")
                            .ifBlank { o.optLong("malId").takeIf { it > 0 }?.toString().orEmpty() },
                        remoteTitle = o.optString("remoteTitle")
                            .ifBlank { o.optString("malTitle") },
                        status = TrackStatus.fromMal(o.optString("status")),
                        chapter = o.optInt("chapter"),
                        // optDouble also reads legacy integer scores (8 -> 8.0).
                        score = TrackerScore.normalize(o.optDouble("score", 0.0)),
                        startDate = o.optString("startDate"),
                        finishDate = o.optString("finishDate"),
                    )
                    if (entry.bookUrl.isNotBlank() && entry.remoteId.isNotBlank()) {
                        put(entry.key, entry)
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private const val KEY_AFTER_READING = "update_after_reading"
    private const val KEY_WHEN_MARKED = "update_when_marked_read"
    private const val KEY_ENTRIES = "entries"
}

class MalException(message: String) : Exception(message)

/**
 * Human-readable MAL HTTP error for the Tracker settings UI. MAL OAuth
 * failures carry `error` plus `error_description`/`message`/`hint`
 * (e.g. invalid_grant / redirect_uri mismatch); surfacing all of them
 * turns a bare "HTTP 400" screenshot into a diagnosable reason. Falls
 * back to the raw body (truncated) when it is not the expected JSON.
 */
internal fun malHttpError(code: Int, body: String): String {
    // Regex, not JSONObject, so this stays unit-testable on the JVM
    // (android org.json is stubbed in unit tests).
    val detail = listOf("error", "error_description", "message", "hint")
        .mapNotNull { key ->
            Regex(""""$key"\s*:\s*"((?:\\.|[^"\\])*)"""")
                .find(body)?.groupValues?.get(1)
                ?.replace("\\\"", "\"")?.replace("\\/", "/")
                ?.trim()?.takeIf { it.isNotBlank() }
        }
        .distinct()
        .joinToString(": ")
        .ifBlank { body.trim().replace(Regex("\\s+"), " ").take(300) }
    return "MyAnimeList HTTP $code" + if (detail.isBlank()) "" else ": $detail"
}

object MalApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val refreshMutex = Mutex()

    /** OAuth return (`yomika://myanimelist-auth?code=…`). */
    suspend fun handleAuthRedirect(uri: Uri): Result<String> = runCatching {
        val code = uri.getQueryParameter("code") ?: throw MalException(
            listOfNotNull(
                uri.getQueryParameter("error"),
                uri.getQueryParameter("error_description"),
                uri.getQueryParameter("message"),
            ).filter { it.isNotBlank() }.joinToString(": ")
                .ifBlank { "MyAnimeList login failed: missing code" },
        )
        val verifier = TrackerStore.pendingVerifier(uri.getQueryParameter("state"))
            ?: throw MalException(
                "MyAnimeList login failed: state mismatch " +
                    "(try logging in again from this app)",
            )
        val tokens = tokenRequest(
            FormBody.Builder()
                .add("client_id", TrackerStore.clientId)
                .add("code", code)
                .add("code_verifier", verifier)
                .add("grant_type", "authorization_code")
                .add("redirect_uri", "yomika://myanimelist-auth")
                .build(),
        )
        val username = fetchUsername(tokens.first)
        TrackerStore.saveTokens(tokens.first, tokens.second, username)
        username
    }.onFailure { TrackerStore.saveError(it.message.orEmpty()) }

    suspend fun search(query: String): List<TrackSearchResult> {
        val q = query.trim().take(64)
        require(q.isNotBlank()) { "empty query" }
        val url = Uri.parse("https://api.myanimelist.net/v2/manga").buildUpon()
            .appendQueryParameter("q", q)
            .appendQueryParameter("limit", "20")
            .appendQueryParameter(
                "fields",
                "id,title,main_picture,mean,media_type,status,start_date,synopsis," +
                    "authors{first_name,last_name},my_list_status",
            )
            .build().toString()
        val body = authedGet(url)
        val data = JSONObject(body).optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until data.length()) {
                val node = data.getJSONObject(i).optJSONObject("node") ?: continue
                val list = node.optJSONObject("my_list_status")
                val authors = node.optJSONArray("authors")?.let { array ->
                    buildList {
                        for (j in 0 until array.length()) {
                            val a = array.getJSONObject(j).optJSONObject("node") ?: continue
                            add(
                                listOf(a.optString("first_name"), a.optString("last_name"))
                                    .filter { it.isNotBlank() }.joinToString(" "),
                            )
                        }
                    }.filter { it.isNotBlank() }.joinToString(", ")
                }.orEmpty()
                add(
                    TrackSearchResult(
                        id = node.optLong("id").toString(),
                        title = node.optString("title"),
                        pictureUrl = node.optJSONObject("main_picture")
                            ?.optString("medium")?.takeIf { it.isNotBlank() },
                        mediaType = node.optString("media_type"),
                        publishingStatus = node.optString("status"),
                        mean = node.optDouble("mean").takeIf { !it.isNaN() && it > 0 },
                        synopsis = node.optString("synopsis"),
                        authors = authors,
                        startDate = node.optString("start_date"),
                        listStatus = list?.optString("status")
                            ?.takeIf { it.isNotBlank() }?.let(TrackStatus::fromMal),
                        listChapter = list?.optInt("num_chapters_read") ?: 0,
                        listScore = (list?.optInt("score") ?: 0).toDouble(),
                        listStartDate = list?.optString("start_date").orEmpty(),
                        listFinishDate = list?.optString("finish_date").orEmpty(),
                    ),
                )
            }
        }.filter { it.id.isNotBlank() && it.id != "0" }
    }

    suspend fun updateListStatus(entry: TrackEntry) {
        val form = FormBody.Builder()
            .add("status", entry.status.malValue)
            .add("num_chapters_read", entry.chapter.coerceAtLeast(0).toString())
            // MAL score is integer-only; local entry keeps its decimal.
            .add("score", TrackerScore.malInt(entry.score).toString())
        if (entry.startDate.isNotBlank()) form.add("start_date", entry.startDate)
        if (entry.status == TrackStatus.Complete && entry.finishDate.isNotBlank()) {
            form.add("finish_date", entry.finishDate)
        }
        authedRequest(
            Request.Builder()
                .url("https://api.myanimelist.net/v2/manga/${entry.remoteId}/my_list_status")
                .put(form.build()),
        )
    }

    suspend fun refreshUsername(): String {
        val username = fetchUsername(validAccessToken())
        TrackerStore.saveTokens(
            TrackerStore.accessToken(), TrackerStore.refreshToken(), username,
        )
        return username
    }

    private suspend fun fetchUsername(accessToken: String): String {
        val body = execute(
            Request.Builder()
                .url("https://api.myanimelist.net/v2/users/@me")
                .header("Authorization", "Bearer $accessToken")
                .build(),
        )
        return JSONObject(body).optString("name")
            .takeIf { it.isNotBlank() } ?: throw MalException("empty username")
    }

    private suspend fun tokenRequest(form: FormBody): Pair<String, String> {
        val body = execute(
            Request.Builder()
                .url("https://myanimelist.net/v1/oauth2/token")
                .post(form)
                .build(),
        )
        val json = JSONObject(body)
        val access = json.optString("access_token")
        val refresh = json.optString("refresh_token")
        if (access.isBlank()) throw MalException("no access token in response")
        return access to refresh
    }

    /** Refresh-on-401, once, serialized so parallel syncs share one refresh. */
    private suspend fun validAccessToken(forceRefresh: Boolean = false): String {
        val current = TrackerStore.accessToken()
        if (current.isNotBlank() && !forceRefresh) return current
        return refreshMutex.withLock {
            val latest = TrackerStore.accessToken()
            if (!forceRefresh && latest.isNotBlank() && latest != current) {
                return@withLock latest
            }
            val refresh = TrackerStore.refreshToken()
            if (refresh.isBlank()) throw MalException("not connected")
            val tokens = tokenRequest(
                FormBody.Builder()
                    .add("client_id", TrackerStore.clientId)
                    .add("grant_type", "refresh_token")
                    .add("refresh_token", refresh)
                    .build(),
            )
            TrackerStore.saveTokens(
                tokens.first,
                tokens.second.ifBlank { refresh },
                TrackerStore.state.value.username,
            )
            tokens.first
        }
    }

    private suspend fun authedGet(url: String): String =
        authedRequest(Request.Builder().url(url))

    private suspend fun authedRequest(builder: Request.Builder): String {
        // MAL rejects some browser user agents on the API host; send none
        // beyond OkHttp's own (Mihon strips its Firefox UA for the same host).
        fun build(token: String) = builder
            .header("Authorization", "Bearer $token")
            .build()
        return try {
            execute(build(validAccessToken()))
        } catch (e: MalException) {
            if (e.message?.contains("HTTP 401") == true) {
                execute(build(validAccessToken(forceRefresh = true)))
            } else {
                throw e
            }
        }
    }

    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw MalException(malHttpError(response.code, body))
            }
            body
        }
    }
}

/** Fire-and-forget progress sync from the reader / mark-as-read paths. */
object TrackerSync {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    enum class Source { AfterReading, MarkedRead }

    fun onChapterRead(bookUrl: String, chapterIndex: Int, source: Source) {
        val state = TrackerStore.state.value
        val enabled = when (source) {
            Source.AfterReading -> state.updateAfterReading
            Source.MarkedRead -> state.updateWhenMarkedRead
        }
        if (!enabled) return
        // Every linked, connected service syncs; progress only moves
        // forward, like Mihon.
        state.entriesForBook(bookUrl)
            .filter { state.account(it.service).connected }
            .filter { chapterIndex > it.chapter }
            .forEach { entry ->
                val updated = entry.copy(
                    chapter = chapterIndex,
                    status = if (entry.status == TrackStatus.PlanToRead) {
                        TrackStatus.Reading
                    } else {
                        entry.status
                    },
                )
                TrackerStore.saveEntry(updated)
                val client = TrackerClients.client(entry.service) ?: return@forEach
                scope.launch {
                    runCatching { client.updateListStatus(updated) }
                        .onFailure { TrackerStore.saveError(it.message.orEmpty()) }
                }
            }
    }
}
