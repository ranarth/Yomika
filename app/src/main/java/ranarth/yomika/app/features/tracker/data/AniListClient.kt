package ranarth.yomika.app.features.tracker.data

import android.net.Uri
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * AniList tracker: OAuth2 implicit grant (mobile flow, no secret),
 * registered Yomika client id ships as the build default
 * (BuildConfig.ANILIST_CLIENT_ID, redirect yomika://anilist-auth) and a
 * client id pasted in Tracker settings overrides it; token returns in
 * the URL fragment and lasts ~1 year with no refresh. GraphQL API;
 * scoreRaw is 0-100, so the
 * local 0.0-10.0 decimal score syncs exactly (8.5 -> 85).
 */
object AniListClient : TrackerClient {
    override val service = TrackerService.AniList

    private const val GRAPHQL = "https://graphql.anilist.co"

    override fun beginLogin(): String? {
        val clientId = TrackerStore.clientIdFor(service)
        if (clientId.isBlank()) return null
        return Uri.parse("https://anilist.co/api/v2/oauth/authorize").buildUpon()
            .appendQueryParameter("client_id", clientId)
            .appendQueryParameter("response_type", "token")
            .build().toString()
    }

    override suspend fun handleAuthRedirect(uri: Uri): Result<String> = runCatching {
        // Implicit grant: #access_token=…&token_type=Bearer&expires_in=…
        val fragment = uri.fragment.orEmpty()
        val params = fragment.split('&').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) null else part.substring(0, idx) to
                Uri.decode(part.substring(idx + 1))
        }.toMap()
        val token = params["access_token"]?.takeIf { it.isNotBlank() }
            ?: uri.getQueryParameter("access_token")?.takeIf { it.isNotBlank() }
            ?: throw TrackerException(
                uri.getQueryParameter("error") ?: "missing access token",
            )
        val username = fetchUsername(token)
        TrackerStore.saveTokens(token, "", username, service)
        username
    }.onFailure { TrackerStore.saveError(it.message.orEmpty()) }

    private suspend fun graphql(
        query: String,
        variables: JSONObject = JSONObject(),
        token: String = TrackerStore.accessToken(service),
    ): JSONObject {
        val payload = JSONObject().put("query", query).put("variables", variables)
        val headers = if (token.isBlank()) {
            emptyMap()
        } else {
            TrackerHttp.bearer(token)
        }
        val json = TrackerHttp.postJson(GRAPHQL, payload, headers)
        json.optJSONArray("errors")?.optJSONObject(0)?.let { error ->
            throw TrackerException(error.optString("message").ifBlank { "AniList error" })
        }
        return json.optJSONObject("data") ?: throw TrackerException("empty response")
    }

    private suspend fun fetchUsername(token: String): String {
        val data = graphql("query { Viewer { id name } }", token = token)
        return data.optJSONObject("Viewer")?.optString("name")
            ?.takeIf { it.isNotBlank() }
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
        val gql = """
            query (${'$'}search: String!) {
              Page(perPage: 25) {
                media(search: ${'$'}search, type: MANGA, format_not_in: [NOVEL]) {
                  id
                  title { userPreferred }
                  coverImage { large }
                  format
                  status
                  description(asHtml: false)
                  averageScore
                  startDate { year month day }
                  staff { edges { role node { name { userPreferred } } } }
                  mediaListEntry {
                    id status progress
                    score(format: POINT_100)
                    startedAt { year month day }
                    completedAt { year month day }
                  }
                }
              }
            }
        """.trimIndent()
        val data = graphql(gql, JSONObject().put("search", q))
        val media = data.optJSONObject("Page")?.optJSONArray("media")
            ?: return emptyList()
        return buildList {
            for (i in 0 until media.length()) {
                val o = media.optJSONObject(i) ?: continue
                val id = o.optLong("id").takeIf { it > 0 } ?: continue
                val entry = o.optJSONObject("mediaListEntry")
                val authors = o.optJSONObject("staff")?.optJSONArray("edges")
                    ?.let { edges ->
                        buildList {
                            for (j in 0 until edges.length()) {
                                val edge = edges.optJSONObject(j) ?: continue
                                val role = edge.optString("role")
                                if (role.contains("Story", true) ||
                                    role.contains("Art", true) ||
                                    role.contains("Original", true)
                                ) {
                                    add(
                                        edge.optJSONObject("node")
                                            ?.optJSONObject("name")
                                            ?.optString("userPreferred").orEmpty(),
                                    )
                                }
                            }
                        }.filter { it.isNotBlank() }.distinct().joinToString(", ")
                    }.orEmpty()
                add(
                    TrackSearchResult(
                        id = id.toString(),
                        title = o.optJSONObject("title")
                            ?.optString("userPreferred").orEmpty(),
                        pictureUrl = o.optJSONObject("coverImage")
                            ?.optString("large")?.takeIf { it.isNotBlank() },
                        mediaType = o.optString("format").lowercase(),
                        publishingStatus = o.optString("status").lowercase(),
                        mean = o.optInt("averageScore").takeIf { it > 0 }
                            ?.div(10.0),
                        synopsis = o.optString("description")
                            .replace(Regex("<[^>]+>"), "").trim(),
                        authors = authors,
                        startDate = fuzzyDate(o.optJSONObject("startDate")),
                        listStatus = entry?.optString("status")?.let(::statusFrom),
                        listChapter = entry?.optInt("progress") ?: 0,
                        listScore = (entry?.optInt("score") ?: 0) / 10.0,
                        listStartDate = fuzzyDate(entry?.optJSONObject("startedAt")),
                        listFinishDate = fuzzyDate(entry?.optJSONObject("completedAt")),
                    ),
                )
            }
        }
    }

    override suspend fun updateListStatus(entry: TrackEntry) {
        val mediaId = entry.remoteId.toLongOrNull()
            ?: throw TrackerException("invalid AniList id")
        // Find the existing list entry id so updates hit the same entry.
        val existingId = runCatching {
            val data = graphql(
                "query (\$id: Int!) { Media(id: \$id, type: MANGA) " +
                    "{ mediaListEntry { id } } }",
                JSONObject().put("id", mediaId),
            )
            data.optJSONObject("Media")?.optJSONObject("mediaListEntry")
                ?.optLong("id")?.takeIf { it > 0 }
        }.getOrNull()
        val variables = JSONObject()
            .put("progress", entry.chapter.coerceAtLeast(0))
            .put(
                "status",
                when (entry.status) {
                    TrackStatus.Reading -> "CURRENT"
                    TrackStatus.Complete -> "COMPLETED"
                    TrackStatus.PlanToRead -> "PLANNING"
                },
            )
            .put(
                "scoreRaw",
                (TrackerScore.normalize(entry.score) * 10).roundToInt()
                    .coerceIn(0, 100),
            )
            .put("startedAt", fuzzyInput(entry.startDate))
            .put(
                "completedAt",
                if (entry.status == TrackStatus.Complete) {
                    fuzzyInput(entry.finishDate)
                } else {
                    JSONObject()
                },
            )
        val mutation = if (existingId != null) {
            variables.put("id", existingId)
            "mutation (\$id: Int, \$progress: Int, \$status: MediaListStatus, " +
                "\$scoreRaw: Int, \$startedAt: FuzzyDateInput, " +
                "\$completedAt: FuzzyDateInput) { SaveMediaListEntry(id: \$id, " +
                "progress: \$progress, status: \$status, scoreRaw: \$scoreRaw, " +
                "startedAt: \$startedAt, completedAt: \$completedAt) { id } }"
        } else {
            variables.put("mediaId", mediaId)
            "mutation (\$mediaId: Int, \$progress: Int, " +
                "\$status: MediaListStatus, \$scoreRaw: Int, " +
                "\$startedAt: FuzzyDateInput, \$completedAt: FuzzyDateInput) " +
                "{ SaveMediaListEntry(mediaId: \$mediaId, progress: \$progress, " +
                "status: \$status, scoreRaw: \$scoreRaw, startedAt: \$startedAt, " +
                "completedAt: \$completedAt) { id } }"
        }
        graphql(mutation, variables)
    }

    private fun statusFrom(value: String): TrackStatus? = when (value) {
        "CURRENT", "REPEATING", "PAUSED" -> TrackStatus.Reading
        "COMPLETED" -> TrackStatus.Complete
        "PLANNING" -> TrackStatus.PlanToRead
        else -> null
    }

    private fun fuzzyDate(o: JSONObject?): String {
        if (o == null) return ""
        val year = o.optInt("year")
        if (year <= 0) return ""
        val month = o.optInt("month").coerceIn(1, 12)
        val day = o.optInt("day").coerceIn(1, 31)
        return "%04d-%02d-%02d".format(year, month, day)
    }

    private fun fuzzyInput(date: String): JSONObject {
        val parts = date.split('-').mapNotNull { it.toIntOrNull() }
        if (parts.size != 3) return JSONObject()
        return JSONObject()
            .put("year", parts[0]).put("month", parts[1]).put("day", parts[2])
    }

}
