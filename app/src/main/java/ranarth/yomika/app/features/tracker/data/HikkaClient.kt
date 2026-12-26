package ranarth.yomika.app.features.tracker.data

import android.net.Uri
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.roundToInt

/**
 * Hikka tracker: custom OAuth (registered Yomika application at
 * hikka.io/settings/applications, redirect yomika://hikka-auth; the app
 * reference is the client id and ships as the build default, the app
 * key is the secret and is pasted in Tracker settings). The token secret is
 * sent in an `auth` header and extended by use (30-minute sliding
 * window); expiration epoch is kept in the refresh-token slot.
 */
object HikkaClient : TrackerClient {
    override val service = TrackerService.Hikka

    private const val API = "https://api.hikka.io"

    override fun beginLogin(): String? {
        val reference = TrackerStore.clientIdFor(service)
        if (reference.isBlank()) return null
        return Uri.parse("https://hikka.io/oauth").buildUpon()
            .appendQueryParameter("reference", reference)
            .appendQueryParameter("scope", "readlist,read:user-details")
            .build().toString()
    }

    override suspend fun handleAuthRedirect(uri: Uri): Result<String> = runCatching {
        val requestReference = uri.getQueryParameter("reference")
            ?: throw TrackerException("missing reference")
        val payload = JSONObject()
            .put("request_reference", requestReference)
            .put("client_secret", TrackerStore.clientSecretFor(service))
        val json = TrackerHttp.postJson("$API/auth/token", payload)
        val secret = json.optString("secret")
        if (secret.isBlank()) throw TrackerException("no token in response")
        val expiration = json.optLong("expiration").toString()
        val username = fetchUsername(secret)
        TrackerStore.saveTokens(secret, expiration, username, service)
        username
    }.onFailure { TrackerStore.saveError(it.message.orEmpty()) }

    private fun request(url: String, token: String): Request.Builder =
        Request.Builder().url(url)
            .header("User-Agent", TrackerHttp.USER_AGENT)
            .header("Accept", "application/json")
            .header("auth", token)

    /** Extends the sliding token when it is close to expiring. */
    private suspend fun ensureFresh() {
        val expiration = TrackerStore.refreshToken(service).toLongOrNull() ?: return
        val now = System.currentTimeMillis() / 1000
        if (expiration - now > 300) return
        val token = TrackerStore.accessToken(service)
        runCatching {
            TrackerHttp.execute(request("$API/user/me", token).build())
            val info = JSONObject(
                TrackerHttp.execute(request("$API/auth/token/info", token).build()),
            )
            val newExpiration = info.optLong("expiration")
            if (newExpiration > 0) {
                TrackerStore.saveTokens(
                    token,
                    newExpiration.toString(),
                    TrackerStore.state.value.account(service).username,
                    service,
                )
            }
        }
    }

    private suspend fun authed(build: (String) -> Request): String {
        ensureFresh()
        val token = TrackerStore.accessToken(service)
        if (token.isBlank()) throw TrackerException("not connected")
        return TrackerHttp.execute(build(token))
    }

    private suspend fun fetchUsername(token: String): String {
        val json = JSONObject(
            TrackerHttp.execute(request("$API/user/me", token).build()),
        )
        return json.optString("username").takeIf { it.isNotBlank() }
            ?: throw TrackerException("empty username")
    }

    override suspend fun refreshUsername(): String {
        ensureFresh()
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
            .put("media_type", JSONArray())
            .put("status", JSONArray())
            .put("only_translated", false)
            .put("magazines", JSONArray())
            .put("genres", JSONArray())
            .put("score", JSONArray().put(0).put(10))
            .put("query", q)
            .put(
                "sort",
                JSONArray().put("score:desc").put("scored_by:desc"),
            )
        val body = authed { token ->
            request("$API/manga?page=1&size=25", token)
                .post(
                    payload.toString()
                        .toRequestBody("application/json".toMediaType()),
                )
                .build()
        }
        val list = JSONObject(body).optJSONArray("list") ?: return emptyList()
        return buildList {
            for (i in 0 until list.length()) {
                val o = list.optJSONObject(i) ?: continue
                val slug = o.optString("slug")
                if (slug.isBlank()) continue
                val read = o.optJSONArray("read")?.optJSONObject(0)
                add(
                    TrackSearchResult(
                        id = slug,
                        title = o.optString("title_en")
                            .ifBlank { o.optString("title_original") }
                            .ifBlank { o.optString("title_ua") },
                        pictureUrl = o.optString("image")
                            .takeIf { it.isNotBlank() && it != "null" },
                        mediaType = o.optString("media_type"),
                        publishingStatus = o.optString("status"),
                        mean = o.optDouble("score")
                            .takeIf { !it.isNaN() && it > 0 },
                        synopsis = "",
                        authors = "",
                        startDate = epochDate(o.optLong("start_date")),
                        listStatus = read?.optString("status")?.let(::statusFrom),
                        listChapter = read?.optInt("chapters") ?: 0,
                        listScore = (read?.optInt("score") ?: 0).toDouble(),
                        listStartDate = epochDate(read?.optLong("start_date") ?: 0),
                        listFinishDate = epochDate(read?.optLong("end_date") ?: 0),
                    ),
                )
            }
        }
    }

    override suspend fun updateListStatus(entry: TrackEntry) {
        val url = "$API/read/manga/${Uri.encode(entry.remoteId)}"
        // Preserve note/volumes/rereads already on Hikka.
        val existing = runCatching {
            JSONObject(authed { token -> request(url, token).build() })
        }.getOrNull()
        val payload = JSONObject()
            .put("note", existing?.optString("note").orEmpty())
            .put("chapters", entry.chapter.coerceAtLeast(0))
            .put("volumes", existing?.optInt("volumes") ?: 0)
            .put("rereads", existing?.optInt("rereads") ?: 0)
            .put(
                "score",
                TrackerScore.normalize(entry.score).roundToInt().coerceIn(0, 10),
            )
            .put(
                "status",
                when (entry.status) {
                    TrackStatus.Reading -> "reading"
                    TrackStatus.Complete -> "completed"
                    TrackStatus.PlanToRead -> "planned"
                },
            )
            .put("start_date", dateEpoch(entry.startDate) ?: JSONObject.NULL)
            .put(
                "end_date",
                if (entry.status == TrackStatus.Complete) {
                    dateEpoch(entry.finishDate) ?: JSONObject.NULL
                } else {
                    JSONObject.NULL
                },
            )
        authed { token ->
            request(url, token)
                .put(
                    payload.toString()
                        .toRequestBody("application/json".toMediaType()),
                )
                .build()
        }
    }

    private fun statusFrom(value: String): TrackStatus? = when (value) {
        "reading", "on_hold" -> TrackStatus.Reading
        "completed" -> TrackStatus.Complete
        "planned" -> TrackStatus.PlanToRead
        else -> null
    }

    private fun epochDate(epoch: Long): String =
        if (epoch <= 0) {
            ""
        } else {
            java.time.Instant.ofEpochSecond(epoch)
                .atZone(ZoneOffset.UTC).toLocalDate().toString()
        }

    private fun dateEpoch(date: String): Long? =
        runCatching {
            LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toEpochSecond()
        }.getOrNull()
}
