package ranarth.yomika.app.features.tracker.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * MangaUpdates tracker: username/password exchanged once for a session
 * token (never stored, no app registration). No dates; score is a
 * separate decimal rating endpoint.
 */
object MangaUpdatesClient : TrackerClient {
    override val service = TrackerService.MangaUpdates

    private const val API = "https://api.mangaupdates.com/v1"

    private fun request(url: String, token: String = ""): Request.Builder {
        val builder = Request.Builder().url(url)
            .header("User-Agent", TrackerHttp.USER_AGENT)
            .header("Accept", "application/json")
        if (token.isNotBlank()) builder.header("Authorization", "Bearer $token")
        return builder
    }

    private fun jsonBody(payload: Any) =
        payload.toString().toRequestBody("application/json".toMediaType())

    override suspend fun loginWithPassword(
        username: String,
        password: String,
    ): String {
        val payload = JSONObject()
            .put("username", username)
            .put("password", password)
        val body = TrackerHttp.execute(
            request("$API/account/login").put(jsonBody(payload)).build(),
        )
        val token = JSONObject(body).optJSONObject("context")
            ?.optString("session_token")?.takeIf { it.isNotBlank() }
            ?: throw TrackerException("no session token in response")
        val name = fetchUsername(token)
        TrackerStore.saveTokens(token, "", name, service)
        return name
    }

    private suspend fun fetchUsername(token: String): String {
        val json = JSONObject(
            TrackerHttp.execute(request("$API/account/profile", token).build()),
        )
        return json.optString("username").takeIf { it.isNotBlank() }
            ?: throw TrackerException("empty username")
    }

    override suspend fun refreshUsername(): String {
        val username = fetchUsername(TrackerStore.accessToken(service))
        TrackerStore.saveTokens(
            TrackerStore.accessToken(service), "", username, service,
        )
        return username
    }

    override suspend fun search(query: String): List<TrackSearchResult> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        val payload = JSONObject()
            .put("search", q)
            .put("filter_types", JSONArray().put("drama cd"))
            .put("perpage", 25)
        val body = TrackerHttp.execute(
            request("$API/series/search").post(jsonBody(payload)).build(),
        )
        val results = JSONObject(body).optJSONArray("results") ?: return emptyList()
        return buildList {
            for (i in 0 until results.length()) {
                val record = results.optJSONObject(i)
                    ?.optJSONObject("record") ?: continue
                val id = record.optLong("series_id").takeIf { it > 0 }
                    ?: continue
                val authors = record.optJSONArray("authors")?.let { array ->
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
                }.orEmpty()
                add(
                    TrackSearchResult(
                        id = id.toString(),
                        title = record.optString("title"),
                        pictureUrl = record.optJSONObject("image")
                            ?.optJSONObject("url")?.optString("original")
                            ?.takeIf { it.isNotBlank() },
                        mediaType = record.optString("type").lowercase(),
                        publishingStatus = "",
                        mean = record.optDouble("bayesian_rating")
                            .takeIf { !it.isNaN() && it > 0 },
                        synopsis = record.optString("description")
                            .replace(Regex("<[^>]+>"), "").trim(),
                        authors = authors,
                        startDate = record.optInt("year").takeIf { it > 0 }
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
        val token = TrackerStore.accessToken(service)
        if (token.isBlank()) throw TrackerException("not connected")
        val seriesId = entry.remoteId.toLongOrNull()
            ?: throw TrackerException("invalid MangaUpdates id")
        val listId = when (entry.status) {
            TrackStatus.Reading -> 0
            TrackStatus.PlanToRead -> 1
            TrackStatus.Complete -> 2
        }
        val update = JSONArray().put(
            JSONObject()
                .put("series", JSONObject().put("id", seriesId))
                .put("list_id", listId)
                .put(
                    "status",
                    JSONObject().put(
                        "chapter", entry.chapter.coerceAtLeast(0),
                    ),
                ),
        )
        try {
            TrackerHttp.execute(
                request("$API/lists/series/update", token)
                    .post(jsonBody(update)).build(),
            )
        } catch (e: TrackerException) {
            // Not on a list yet: create, then apply progress.
            val create = JSONArray().put(
                JSONObject()
                    .put("series", JSONObject().put("id", seriesId))
                    .put("list_id", listId),
            )
            TrackerHttp.execute(
                request("$API/lists/series", token)
                    .post(jsonBody(create)).build(),
            )
            TrackerHttp.execute(
                request("$API/lists/series/update", token)
                    .post(jsonBody(update)).build(),
            )
        }
        // Score lives on its own endpoint; 0 clears it.
        val score = TrackerScore.normalize(entry.score)
        if (score > 0) {
            TrackerHttp.execute(
                request("$API/series/$seriesId/rating", token)
                    .put(jsonBody(JSONObject().put("rating", score))).build(),
            )
        } else {
            runCatching {
                TrackerHttp.execute(
                    request("$API/series/$seriesId/rating", token)
                        .delete().build(),
                )
            }
        }
    }
}
