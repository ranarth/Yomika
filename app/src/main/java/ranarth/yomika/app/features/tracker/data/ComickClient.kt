package ranarth.yomika.app.features.tracker.data

import android.net.Uri
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Comick (comick.dev) tracker: OAuth2 authorization code + S256 PKCE,
 * public native client (registered Yomika app with library writes
 * enabled; client id defaults in build config, redirect
 * ranarth.yomika.app:/comick-auth — Comick requires a native
 * reverse-domain scheme with the naming authority omitted).
 * Access token 15 min, rotating refresh 30 days.
 * No dates on Comick; rating integer 1-10.
 */
object ComickClient : TrackerClient {
    override val service = TrackerService.Comick

    private const val OAUTH = "https://comick.dev/api/auth/oauth2"
    private const val API = "https://api.comick.dev/integrations/v1"
    private const val SCOPES = "library:read library:write offline_access"

    override fun beginLogin(): String? = TrackerOAuth.beginLogin(
        service,
        "$OAUTH/authorize",
        mapOf("scope" to SCOPES, "resource" to API),
    )

    override suspend fun handleAuthRedirect(uri: Uri): Result<String> = runCatching {
        val tokens = TrackerOAuth.exchangeCode(
            service, uri, "$OAUTH/token", mapOf("resource" to API),
        )
        // library:write is unchecked by default on the consent screen and
        // offline_access may be declined; both are required to sync.
        if (!tokens.scope.contains("library:write")) {
            throw TrackerException(
                "Permission to add/remove manga from your library is required " +
                    "(tick library writes on the Comick consent screen).",
            )
        }
        if (tokens.refresh.isBlank()) {
            throw TrackerException(
                "Permission for ongoing synchronisation is required.",
            )
        }
        val username = fetchUsername(tokens.access)
        TrackerStore.saveTokens(tokens.access, tokens.refresh, username, service)
        username
    }.onFailure { TrackerStore.saveError(it.message.orEmpty()) }

    private suspend fun refresh(): String =
        TrackerOAuth.refresh(service, "$OAUTH/token", mapOf("resource" to API))

    private suspend fun authed(build: (String) -> okhttp3.Request): String =
        TrackerOAuth.authed(service, ::refresh, build)

    private suspend fun fetchUsername(token: String): String {
        val json = JSONObject(
            TrackerHttp.execute(TrackerOAuth.request("$API/me", token).build()),
        )
        return json.optString("username").takeIf { it.isNotBlank() && it != "null" }
            ?: json.optString("id").takeIf { it.isNotBlank() }
            ?: throw TrackerException("empty username")
    }

    override suspend fun refreshUsername(): String {
        val username = fetchUsername(
            TrackerStore.accessToken(service).ifBlank { refresh() },
        )
        TrackerStore.saveTokens(
            TrackerStore.accessToken(service),
            TrackerStore.refreshToken(service),
            username,
            service,
        )
        return username
    }

    override suspend fun search(query: String): List<TrackSearchResult> {
        val q = query.trim().take(100)
        if (q.length < 2) return emptyList()
        val url = Uri.parse("$API/titles").buildUpon()
            .appendQueryParameter("q", q)
            .appendQueryParameter("media_type", "manga")
            .appendQueryParameter("limit", "20")
            .build().toString()
        val body = authed { TrackerOAuth.request(url, it).build() }
        val data = JSONObject(body).optJSONArray("data") ?: return emptyList()
        return buildList {
            for (i in 0 until data.length()) {
                val o = data.optJSONObject(i) ?: continue
                val hid = o.optString("hid")
                if (hid.isBlank()) continue
                add(
                    TrackSearchResult(
                        id = hid,
                        title = o.optString("title"),
                        pictureUrl = o.optString("cover_url")
                            .takeIf { it.isNotBlank() && it != "null" },
                        mediaType = o.optString("media_type"),
                        publishingStatus = when (o.optInt("status", 0)) {
                            1 -> "ongoing"
                            2 -> "completed"
                            3 -> "cancelled"
                            4 -> "hiatus"
                            else -> ""
                        },
                        mean = o.optDouble("bayesian_rating")
                            .takeIf { !it.isNaN() && it > 0 },
                        synopsis = o.optString("description"),
                        authors = "",
                        startDate = o.optInt("year").takeIf { it > 0 }
                            ?.toString().orEmpty(),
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
        // PUT adds-or-updates; status required when adding. Rating is an
        // integer 1-10 (0 clears), progress a string chapter number.
        val payload = JSONObject()
            .put(
                "status",
                when (entry.status) {
                    TrackStatus.Reading -> 1
                    TrackStatus.Complete -> 2
                    TrackStatus.PlanToRead -> 5
                },
            )
            .put(
                "progress",
                if (entry.chapter > 0) {
                    JSONObject().put("number", entry.chapter.toString())
                } else {
                    JSONObject.NULL
                },
            )
            .put(
                "rating",
                TrackerScore.normalize(entry.score).roundToInt()
                    .takeIf { it in 1..10 } ?: JSONObject.NULL,
            )
        val url = "$API/me/library/${Uri.encode(entry.remoteId)}"
        authed { token ->
            TrackerOAuth.request(url, token)
                .put(payload.toString().toRequestBody("application/json".toMediaType()))
                .build()
        }
    }
}
