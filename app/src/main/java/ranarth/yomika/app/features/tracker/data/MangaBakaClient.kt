package ranarth.yomika.app.features.tracker.data

import android.net.Uri
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * MangaBaka tracker: OAuth2 authorization code + S256 PKCE, public
 * native client (registered Yomika app is the build default in
 * BuildConfig.MANGABAKA_CLIENT_ID, redirect yomika://mangabaka-auth;
 * a client id pasted in Tracker settings overrides it).
 * Rating is 0-100; local 0.0-10.0 score scales x10.
 */
object MangaBakaClient : TrackerClient {
    override val service = TrackerService.MangaBaka

    private const val AUTH = "https://mangabaka.org/auth/oauth2"
    private const val API = "https://api.mangabaka.org/v1"
    private const val SCOPES = "openid library.read library.write offline_access"

    override fun beginLogin(): String? = TrackerOAuth.beginLogin(
        service,
        "$AUTH/authorize",
        mapOf("scope" to SCOPES),
    )

    override suspend fun handleAuthRedirect(uri: Uri): Result<String> = runCatching {
        val tokens = TrackerOAuth.exchangeCode(service, uri, "$AUTH/token")
        val username = fetchUsername(tokens.access)
        TrackerStore.saveTokens(tokens.access, tokens.refresh, username, service)
        username
    }.onFailure { TrackerStore.saveError(it.message.orEmpty()) }

    private suspend fun refresh(): String =
        TrackerOAuth.refresh(service, "$AUTH/token")

    private suspend fun authed(build: (String) -> okhttp3.Request): String =
        TrackerOAuth.authed(service, ::refresh, build)

    private suspend fun fetchUsername(token: String): String {
        val json = JSONObject(
            TrackerHttp.execute(TrackerOAuth.request("$API/my/profile", token).build()),
        )
        val data = json.optJSONObject("data") ?: json
        return data.optString("nickname").takeIf { it.isNotBlank() && it != "null" }
            ?: data.optString("preferred_username")
                .takeIf { it.isNotBlank() && it != "null" }
            ?: data.optString("id").takeIf { it.isNotBlank() }
            ?: throw TrackerException("empty username")
    }

    override suspend fun refreshUsername(): String {
        val username = fetchUsername(TrackerStore.accessToken(service))
        TrackerStore.saveTokens(
            TrackerStore.accessToken(service),
            TrackerStore.refreshToken(service),
            username,
            service,
        )
        return username
    }

    override suspend fun search(query: String): List<TrackSearchResult> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        val url = Uri.parse("$API/series/search").buildUpon()
            .appendQueryParameter("q", q)
            .appendQueryParameter("type_not", "novel")
            .build().toString()
        // Search is unauthenticated; still send the token when present.
        val token = TrackerStore.accessToken(service)
        val body = if (token.isBlank()) {
            TrackerHttp.execute(
                okhttp3.Request.Builder().url(url)
                    .header("User-Agent", TrackerHttp.USER_AGENT)
                    .header("Accept", "application/json")
                    .build(),
            )
        } else {
            authed { TrackerOAuth.request(url, it).build() }
        }
        val root = JSONObject(body)
        val data = root.optJSONArray("data") ?: root.optJSONArray("results")
            ?: return emptyList()
        return buildList {
            for (i in 0 until data.length()) {
                val o = data.optJSONObject(i) ?: continue
                val id = o.optLong("id").takeIf { it > 0 }?.toString()
                    ?: o.optString("id").takeIf { it.isNotBlank() }
                    ?: continue
                add(
                    TrackSearchResult(
                        id = id,
                        title = o.optString("title")
                            .ifBlank { o.optString("name") },
                        pictureUrl = o.optJSONObject("cover")?.optString("url")
                            ?.takeIf { it.isNotBlank() }
                            ?: o.optString("cover_url")
                                .takeIf { it.isNotBlank() && it != "null" }
                            ?: o.optString("image_url")
                                .takeIf { it.isNotBlank() && it != "null" },
                        mediaType = o.optString("type"),
                        publishingStatus = o.optString("status"),
                        mean = o.optDouble("rating")
                            .takeIf { !it.isNaN() && it > 0 }
                            ?.let { if (it > 10) it / 10 else it },
                        synopsis = o.optString("description")
                            .ifBlank { o.optString("synopsis") },
                        authors = o.optJSONArray("authors")?.let { array ->
                            buildList {
                                for (j in 0 until array.length()) {
                                    val a = array.opt(j)
                                    add(
                                        when (a) {
                                            is JSONObject -> a.optString("name")
                                            else -> a?.toString().orEmpty()
                                        },
                                    )
                                }
                            }.filter { it.isNotBlank() }.joinToString(", ")
                        }.orEmpty(),
                        startDate = o.optString("published_start_date")
                            .ifBlank { o.optString("start_date") },
                        listStatus = null,
                        listChapter = 0,
                        listScore = 0.0,
                        listStartDate = "",
                        listFinishDate = "",
                    ),
                )
            }
        }.filter { it.title.isNotBlank() }
    }

    override suspend fun updateListStatus(entry: TrackEntry) {
        val payload = JSONObject()
            .put(
                "state",
                when (entry.status) {
                    TrackStatus.Reading -> "reading"
                    TrackStatus.Complete -> "completed"
                    TrackStatus.PlanToRead -> "plan_to_read"
                },
            )
            .put(
                "progress_chapter",
                entry.chapter.takeIf { it > 0 } ?: JSONObject.NULL,
            )
            .put(
                "rating",
                (TrackerScore.normalize(entry.score) * 10).roundToInt()
                    .takeIf { it > 0 } ?: JSONObject.NULL,
            )
            .put("start_date", entry.startDate.ifBlank { null } ?: JSONObject.NULL)
            .put(
                "finish_date",
                if (entry.status == TrackStatus.Complete) {
                    entry.finishDate.ifBlank { null } ?: JSONObject.NULL
                } else {
                    JSONObject.NULL
                },
            )
        val url = "$API/my/library/${Uri.encode(entry.remoteId)}"
        val body = payload.toString().toRequestBody("application/json".toMediaType())
        try {
            authed { token -> TrackerOAuth.request(url, token).put(body).build() }
        } catch (e: TrackerException) {
            // Not in library yet: create with POST, then the same fields.
            if (e.message?.startsWith("HTTP 404") == true) {
                authed { token -> TrackerOAuth.request(url, token).post(body).build() }
            } else {
                throw e
            }
        }
    }
}
