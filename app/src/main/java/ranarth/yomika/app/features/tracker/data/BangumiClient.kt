package ranarth.yomika.app.features.tracker.data

import android.net.Uri
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Bangumi (bgm.tv) tracker: OAuth2 authorization code with client
 * id+secret (registered Yomika app id is the build default, callback
 * yomika://bangumi-auth; the secret is pasted in Tracker settings and
 * never committed). Book subjects (type 1); rate is integer 0-10;
 * no reading dates on Bangumi.
 */
object BangumiClient : TrackerClient {
    override val service = TrackerService.Bangumi

    private const val API = "https://api.bgm.tv"
    // Bangumi requires an identifying User-Agent for API clients.
    private const val UA =
        "ranarth/Yomika (Android) (https://github.com/ranarth/Yomika)"

    override fun beginLogin(): String? = TrackerOAuth.beginLogin(
        service, "https://bgm.tv/oauth/authorize", pkce = false,
    )

    override suspend fun handleAuthRedirect(uri: Uri): Result<String> = runCatching {
        val tokens = TrackerOAuth.exchangeCode(
            service, uri, "https://bgm.tv/oauth/access_token", pkce = false,
        )
        val username = fetchUsername(tokens.access)
        TrackerStore.saveTokens(tokens.access, tokens.refresh, username, service)
        username
    }.onFailure { TrackerStore.saveError(it.message.orEmpty()) }

    private suspend fun refresh(): String =
        TrackerOAuth.refresh(service, "https://bgm.tv/oauth/access_token")

    private fun request(url: String, token: String): Request.Builder =
        Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")

    private suspend fun authed(build: (String) -> Request): String =
        TrackerOAuth.authed(service, ::refresh, build)

    private suspend fun fetchUsername(token: String): String {
        val json = JSONObject(
            TrackerHttp.execute(request("$API/v0/me", token).build()),
        )
        return json.optString("username").takeIf { it.isNotBlank() }
            ?: json.optString("nickname").takeIf { it.isNotBlank() }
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
        val payload = JSONObject()
            .put("keyword", q)
            .put("sort", "match")
            .put("filter", JSONObject().put("type", JSONArray().put(1)))
        val body = authed { token ->
            request("$API/v0/search/subjects?limit=20", token)
                .post(
                    payload.toString()
                        .toRequestBody("application/json".toMediaType()),
                )
                .build()
        }
        val data = JSONObject(body).optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until data.length()) {
                val o = data.optJSONObject(i) ?: continue
                val id = o.optLong("id").takeIf { it > 0 } ?: continue
                add(
                    TrackSearchResult(
                        id = id.toString(),
                        title = o.optString("name_cn")
                            .ifBlank { o.optString("name") },
                        pictureUrl = o.optJSONObject("images")
                            ?.optString("common")?.takeIf { it.isNotBlank() },
                        mediaType = o.optString("platform"),
                        publishingStatus = "",
                        mean = o.optJSONObject("rating")?.optDouble("score")
                            ?.takeIf { !it.isNaN() && it > 0 },
                        synopsis = o.optString("summary"),
                        authors = "",
                        startDate = o.optString("date"),
                        listStatus = null,
                        listChapter = 0,
                        listScore = 0.0,
                        listStartDate = "",
                        listFinishDate = "",
                    ),
                )
            }
        }
    }

    override suspend fun updateListStatus(entry: TrackEntry) {
        val payload = JSONObject()
            .put(
                "type",
                when (entry.status) {
                    TrackStatus.PlanToRead -> 1
                    TrackStatus.Complete -> 2
                    TrackStatus.Reading -> 3
                },
            )
            .put(
                "rate",
                TrackerScore.normalize(entry.score).roundToInt().coerceIn(0, 10),
            )
            .put("ep_status", entry.chapter.coerceAtLeast(0))
            .put("private", false)
        val url = "$API/v0/users/-/collections/${Uri.encode(entry.remoteId)}"
        val body = payload.toString().toRequestBody("application/json".toMediaType())
        try {
            authed { token -> request(url, token).patch(body).build() }
        } catch (e: TrackerException) {
            if (e.message?.startsWith("HTTP 404") == true) {
                authed { token -> request(url, token).post(body).build() }
            } else {
                throw e
            }
        }
    }
}
