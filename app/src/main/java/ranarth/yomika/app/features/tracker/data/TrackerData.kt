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
    val malId: Long,
    val malTitle: String,
    val status: TrackStatus = TrackStatus.Reading,
    val chapter: Int = 0,
    // Local score may be decimal (e.g. 8.5); MAL only accepts integers,
    // see TrackerScore.malInt for the sync conversion.
    val score: Double = 0.0,
    val startDate: String = "",
    val finishDate: String = "",
)

data class MalSearchResult(
    val id: Long,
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
    val username: String = "",
    val connected: Boolean = false,
    val updateAfterReading: Boolean = true,
    val updateWhenMarkedRead: Boolean = true,
    val entries: Map<String, TrackEntry> = emptyMap(),
    val lastError: String = "",
)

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
            username = p.getString(KEY_USERNAME, "").orEmpty(),
            connected = !p.getString(KEY_ACCESS, "").isNullOrBlank(),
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

    fun entryFor(bookUrl: String): TrackEntry? = _state.value.entries[bookUrl]

    fun saveEntry(entry: TrackEntry) {
        val entries = _state.value.entries + (entry.bookUrl to entry)
        prefs?.edit()?.putString(KEY_ENTRIES, encodeEntries(entries))?.apply()
        update { it.copy(entries = entries) }
    }

    fun removeEntry(bookUrl: String) {
        val entries = _state.value.entries - bookUrl
        prefs?.edit()?.putString(KEY_ENTRIES, encodeEntries(entries))?.apply()
        update { it.copy(entries = entries) }
    }

    fun disconnect() {
        prefs?.edit()
            ?.remove(KEY_ACCESS)?.remove(KEY_REFRESH)?.remove(KEY_USERNAME)
            ?.remove(KEY_VERIFIER)?.remove(KEY_STATE)
            ?.apply()
        update { it.copy(username = "", connected = false, lastError = "") }
    }

    internal fun accessToken(): String = prefs?.getString(KEY_ACCESS, "").orEmpty()
    internal fun refreshToken(): String = prefs?.getString(KEY_REFRESH, "").orEmpty()

    internal fun saveTokens(access: String, refresh: String, username: String) {
        prefs?.edit()
            ?.putString(KEY_ACCESS, access)
            ?.putString(KEY_REFRESH, refresh)
            ?.putString(KEY_USERNAME, username)
            ?.remove(KEY_VERIFIER)?.remove(KEY_STATE)
            ?.apply()
        update { it.copy(username = username, connected = true, lastError = "") }
    }

    internal fun saveError(message: String) = update { it.copy(lastError = message) }

    /** Builds the authorize URL and stashes verifier+state for the return. */
    fun beginLogin(): String? {
        if (!clientIdConfigured) return null
        val verifier = randomToken(64)
        val state = randomToken(24)
        prefs?.edit()?.putString(KEY_VERIFIER, verifier)?.putString(KEY_STATE, state)?.apply()
        return Uri.parse("https://myanimelist.net/v1/oauth2/authorize").buildUpon()
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("code_challenge", verifier)
            .appendQueryParameter("code_challenge_method", "plain")
            .appendQueryParameter("state", state)
            .build().toString()
    }

    internal fun pendingVerifier(state: String?): String? {
        val savedState = prefs?.getString(KEY_STATE, "").orEmpty()
        if (savedState.isBlank() || savedState != state) return null
        return prefs?.getString(KEY_VERIFIER, "")?.takeIf { it.isNotBlank() }
    }

    private fun randomToken(length: Int): String {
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
                    .put("bookUrl", e.bookUrl).put("malId", e.malId)
                    .put("malTitle", e.malTitle).put("status", e.status.malValue)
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
                        malId = o.optLong("malId"),
                        malTitle = o.optString("malTitle"),
                        status = TrackStatus.fromMal(o.optString("status")),
                        chapter = o.optInt("chapter"),
                        // optDouble also reads legacy integer scores (8 -> 8.0).
                        score = TrackerScore.normalize(o.optDouble("score", 0.0)),
                        startDate = o.optString("startDate"),
                        finishDate = o.optString("finishDate"),
                    )
                    if (entry.bookUrl.isNotBlank() && entry.malId > 0) {
                        put(entry.bookUrl, entry)
                    }
                }
            }
        }.getOrDefault(emptyMap())
    }

    private const val KEY_ACCESS = "mal_access_token"
    private const val KEY_REFRESH = "mal_refresh_token"
    private const val KEY_USERNAME = "mal_username"
    private const val KEY_VERIFIER = "mal_code_verifier"
    private const val KEY_STATE = "mal_oauth_state"
    private const val KEY_AFTER_READING = "update_after_reading"
    private const val KEY_WHEN_MARKED = "update_when_marked_read"
    private const val KEY_ENTRIES = "entries"
}

class MalException(message: String) : Exception(message)

object MalApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val refreshMutex = Mutex()

    /** OAuth return (`yomika://myanimelist-auth?code=…&state=…`). */
    suspend fun handleAuthRedirect(uri: Uri): Result<String> = runCatching {
        val code = uri.getQueryParameter("code")
            ?: throw MalException(uri.getQueryParameter("error") ?: "missing code")
        val verifier = TrackerStore.pendingVerifier(uri.getQueryParameter("state"))
            ?: throw MalException("state mismatch")
        val tokens = tokenRequest(
            FormBody.Builder()
                .add("client_id", TrackerStore.clientId)
                .add("code", code)
                .add("code_verifier", verifier)
                .add("grant_type", "authorization_code")
                .build(),
        )
        val username = fetchUsername(tokens.first)
        TrackerStore.saveTokens(tokens.first, tokens.second, username)
        username
    }.onFailure { TrackerStore.saveError(it.message.orEmpty()) }

    suspend fun search(query: String): List<MalSearchResult> {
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
                    MalSearchResult(
                        id = node.optLong("id"),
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
        }.filter { it.id > 0 }
    }

    /**
     * Tracker search for any plugin's Book Detail: exact title first, then
     * [TrackerSearch.titleFallbacks] (bracketed alias, normalized, shorter
     * titles), then works by the Book Detail [author]. An exact-search
     * failure (offline, auth) propagates instead of being masked by
     * fallback attempts; a failing fallback query is skipped.
     */
    suspend fun searchWithFallback(
        title: String,
        author: String,
    ): MalSearchOutcome {
        val exact = search(title)
        if (exact.isNotEmpty()) {
            return MalSearchOutcome(
                TrackerSearch.rankByAuthor(exact, author),
                title.trim(),
            )
        }
        for (query in TrackerSearch.titleFallbacks(title)) {
            val results = runCatching { search(query) }.getOrNull().orEmpty()
            if (results.isNotEmpty()) {
                return MalSearchOutcome(
                    TrackerSearch.rankByAuthor(results, author),
                    query,
                )
            }
        }
        for (authorQuery in TrackerSearch.authorQueries(author)) {
            val raw = runCatching { search(authorQuery) }.getOrNull().orEmpty()
            val candidates = TrackerSearch.authorCandidates(raw, authorQuery, title)
            if (candidates.isNotEmpty()) {
                return MalSearchOutcome(candidates, authorQuery, viaAuthor = true)
            }
        }
        return MalSearchOutcome(emptyList(), title.trim())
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
                .url("https://api.myanimelist.net/v2/manga/${entry.malId}/my_list_status")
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
            if (e.message?.startsWith("HTTP 401") == true) {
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
                val detail = runCatching {
                    val json = JSONObject(body)
                    json.optString("error").ifBlank { json.optString("message") }
                }.getOrDefault("")
                throw MalException(
                    "HTTP ${response.code}" + if (detail.isBlank()) "" else ": $detail",
                )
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
        if (!state.connected) return
        val enabled = when (source) {
            Source.AfterReading -> state.updateAfterReading
            Source.MarkedRead -> state.updateWhenMarkedRead
        }
        if (!enabled) return
        val entry = state.entries[bookUrl] ?: return
        // Progress only moves forward, like Mihon.
        if (chapterIndex <= entry.chapter) return
        val updated = entry.copy(
            chapter = chapterIndex,
            status = if (entry.status == TrackStatus.PlanToRead) {
                TrackStatus.Reading
            } else {
                entry.status
            },
        )
        TrackerStore.saveEntry(updated)
        scope.launch {
            runCatching { MalApi.updateListStatus(updated) }
                .onFailure { TrackerStore.saveError(it.message.orEmpty()) }
        }
    }
}
