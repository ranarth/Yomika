package ranarth.yomika.app.features.tracker.data

import okhttp3.FormBody
import okhttp3.Request
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Kitsu tracker: OAuth2 password grant (email + password exchanged once,
 * never stored; app registration does not exist and the official docs
 * allow omitting client credentials). GraphQL API like Mihon; rating is
 * 2-20, so local 0.0-10.0 score syncs as score x2.
 */
object KitsuClient : TrackerClient {
    override val service = TrackerService.Kitsu

    private const val TOKEN_URL = "https://kitsu.app/api/oauth/token"
    private const val GRAPHQL = "https://kitsu.app/api/graphql"

    override suspend fun loginWithPassword(
        username: String,
        password: String,
    ): String {
        val tokens = tokenRequest(
            FormBody.Builder()
                .add("grant_type", "password")
                .add("username", username)
                .add("password", password)
                .build(),
        )
        val name = fetchUsername(tokens.first)
        TrackerStore.saveTokens(tokens.first, tokens.second, name, service)
        return name
    }

    private suspend fun tokenRequest(form: FormBody): Pair<String, String> {
        val body = TrackerHttp.execute(
            Request.Builder().url(TOKEN_URL)
                .header("User-Agent", TrackerHttp.USER_AGENT)
                .header("Accept", "application/json")
                .post(form)
                .build(),
        )
        val json = JSONObject(body)
        val access = json.optString("access_token")
        if (access.isBlank()) throw TrackerException("no access token in response")
        return access to json.optString("refresh_token")
    }

    private suspend fun refresh(): String {
        val refresh = TrackerStore.refreshToken(service)
        if (refresh.isBlank()) throw TrackerException("not connected")
        val tokens = tokenRequest(
            FormBody.Builder()
                .add("grant_type", "refresh_token")
                .add("refresh_token", refresh)
                .build(),
        )
        TrackerStore.saveTokens(
            tokens.first,
            tokens.second.ifBlank { refresh },
            TrackerStore.state.value.account(service).username,
            service,
        )
        return tokens.first
    }

    private suspend fun graphql(
        query: String,
        variables: JSONObject = JSONObject(),
        token: String = TrackerStore.accessToken(service),
    ): JSONObject {
        val payload = JSONObject().put("query", query).put("variables", variables)
        val json = try {
            TrackerHttp.postJson(GRAPHQL, payload, TrackerHttp.bearer(token))
        } catch (e: TrackerException) {
            if (e.message?.startsWith("HTTP 401") == true &&
                TrackerStore.refreshToken(service).isNotBlank()
            ) {
                TrackerHttp.postJson(
                    GRAPHQL, payload, TrackerHttp.bearer(refresh()),
                )
            } else {
                throw e
            }
        }
        json.optJSONArray("errors")?.optJSONObject(0)?.let { error ->
            throw TrackerException(error.optString("message").ifBlank { "Kitsu error" })
        }
        return json.optJSONObject("data") ?: throw TrackerException("empty response")
    }

    private suspend fun fetchUsername(token: String): String {
        val data = graphql(
            "query { currentAccount { id profile { name } } }",
            token = token,
        )
        return data.optJSONObject("currentAccount")
            ?.optJSONObject("profile")?.optString("name")
            ?.takeIf { it.isNotBlank() }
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

    private val mangaFields = """
        id slug titles { preferred } chapterCount status subtype startDate
        averageRating
        myLibraryEntry { id status progress rating startedAt finishedAt }
    """.trimIndent()

    override suspend fun search(query: String): List<TrackSearchResult> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        val data = graphql(
            "query (\$query: String!) { searchMangaByTitle(title: \$query) " +
                "{ nodes { $mangaFields } } }",
            JSONObject().put("query", q),
        )
        val nodes = data.optJSONObject("searchMangaByTitle")
            ?.optJSONArray("nodes") ?: return emptyList()
        return buildList {
            for (i in 0 until nodes.length()) {
                val o = nodes.optJSONObject(i) ?: continue
                if (o.optString("subtype").equals("NOVEL", true)) continue
                add(toResult(o))
            }
        }.filter { it.id.isNotBlank() && it.title.isNotBlank() }
    }

    private fun toResult(o: JSONObject): TrackSearchResult {
        val entry = o.optJSONObject("myLibraryEntry")
        return TrackSearchResult(
            id = o.optString("id"),
            title = o.optJSONObject("titles")?.optString("preferred").orEmpty()
                .ifBlank { o.optString("slug") },
            pictureUrl = null,
            mediaType = o.optString("subtype").lowercase(),
            publishingStatus = o.optString("status").lowercase(),
            mean = o.optDouble("averageRating")
                .takeIf { !it.isNaN() && it > 0 }
                ?.let { if (it > 10) it / 10 else it },
            synopsis = "",
            authors = "",
            startDate = o.optString("startDate").take(10),
            listStatus = entry?.optString("status")?.let(::statusFrom),
            listChapter = entry?.optInt("progress") ?: 0,
            listScore = (entry?.optInt("rating") ?: 0) / 2.0,
            listStartDate = entry?.optString("startedAt").orEmpty().take(10),
            listFinishDate = entry?.optString("finishedAt").orEmpty().take(10),
        )
    }

    override suspend fun updateListStatus(entry: TrackEntry) {
        // Read first: create fails when an entry already exists.
        val existing = runCatching {
            val data = graphql(
                "query (\$id: ID!) { findMangaById(id: \$id) " +
                    "{ myLibraryEntry { id } } }",
                JSONObject().put("id", entry.remoteId),
            )
            data.optJSONObject("findMangaById")
                ?.optJSONObject("myLibraryEntry")?.optString("id")
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
        val rating = (TrackerScore.normalize(entry.score) * 2).roundToInt()
            .takeIf { it in 2..20 }
        val status = when (entry.status) {
            TrackStatus.Reading -> "CURRENT"
            TrackStatus.Complete -> "COMPLETED"
            TrackStatus.PlanToRead -> "PLANNED"
        }
        if (existing != null) {
            val input = JSONObject()
                .put("id", existing)
                .put("status", status)
                .put("progress", entry.chapter.coerceAtLeast(0))
                .put("rating", rating ?: JSONObject.NULL)
                .put(
                    "startedAt",
                    entry.startDate.takeIf { it.isNotBlank() }
                        ?.let { "${it}T00:00:00Z" } ?: JSONObject.NULL,
                )
                .put(
                    "finishedAt",
                    if (entry.status == TrackStatus.Complete) {
                        entry.finishDate.takeIf { it.isNotBlank() }
                            ?.let { "${it}T00:00:00Z" } ?: JSONObject.NULL
                    } else {
                        JSONObject.NULL
                    },
                )
            graphql(
                "mutation (\$input: LibraryEntryUpdateInput!) " +
                    "{ libraryEntry { update(input: \$input) " +
                    "{ libraryEntry { id } errors { message } } } }",
                JSONObject().put("input", input),
            )
        } else {
            val input = JSONObject()
                .put("mediaId", entry.remoteId)
                .put("mediaType", "MANGA")
                .put("status", status)
                .put("progress", entry.chapter.coerceAtLeast(0))
                .put("private", false)
            rating?.let { input.put("rating", it) }
            graphql(
                "mutation (\$input: LibraryEntryCreateInput!) " +
                    "{ libraryEntry { create(input: \$input) " +
                    "{ libraryEntry { id } errors { message } } } }",
                JSONObject().put("input", input),
            )
        }
    }

    private fun statusFrom(value: String): TrackStatus? = when (value.uppercase()) {
        "CURRENT", "ON_HOLD" -> TrackStatus.Reading
        "COMPLETED" -> TrackStatus.Complete
        "PLANNED" -> TrackStatus.PlanToRead
        else -> null
    }
}
