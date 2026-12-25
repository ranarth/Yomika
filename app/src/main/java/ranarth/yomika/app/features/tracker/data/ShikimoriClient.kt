package ranarth.yomika.app.features.tracker.data

import android.net.Uri
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import kotlin.math.roundToInt

/**
 * Shikimori tracker: OAuth2 authorization code + PKCE S256 with client
 * id/secret (user registers at shikimori.io/oauth/applications, redirect
 * yomika://shikimori-auth, scope user_rates). User-Agent must contain
 * the registered app name. Score integer 0-10, no reading dates.
 */
object ShikimoriClient : TrackerClient {
    override val service = TrackerService.Shikimori

    private const val BASE = "https://shikimori.io"
    private const val UA = "Yomika"

    override fun beginLogin(): String? = TrackerOAuth.beginLogin(
        service,
        "$BASE/oauth/authorize",
        mapOf("scope" to "user_rates"),
    )

    override suspend fun handleAuthRedirect(uri: Uri): Result<String> = runCatching {
        val tokens = TrackerOAuth.exchangeCode(service, uri, "$BASE/oauth/token")
        val username = fetchUsername(tokens.access)
        TrackerStore.saveTokens(tokens.access, tokens.refresh, username, service)
        username
    }.onFailure { TrackerStore.saveError(it.message.orEmpty()) }

    private suspend fun refresh(): String =
        TrackerOAuth.refresh(service, "$BASE/oauth/token")

    private fun request(url: String, token: String): Request.Builder =
        Request.Builder().url(url)
            .header("User-Agent", UA)
            .header("Accept", "application/json")
            .header("Authorization", "Bearer $token")

    private suspend fun authed(build: (String) -> Request): String =
        TrackerOAuth.authed(service, ::refresh, build)

    private suspend fun whoami(token: String): JSONObject = JSONObject(
        TrackerHttp.execute(request("$BASE/api/users/whoami", token).build()),
    )

    private suspend fun fetchUsername(token: String): String =
        whoami(token).optString("nickname").takeIf { it.isNotBlank() }
            ?: throw TrackerException("empty username")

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

    private suspend fun graphql(query: String, variables: JSONObject): JSONObject {
        val payload = JSONObject().put("query", query).put("variables", variables)
        val body = authed { token ->
            request("$BASE/api/graphql", token)
                .post(
                    payload.toString()
                        .toRequestBody("application/json".toMediaType()),
                )
                .build()
        }
        val json = JSONObject(body)
        json.optJSONArray("errors")?.optJSONObject(0)?.let { error ->
            throw TrackerException(
                error.optString("message").ifBlank { "Shikimori error" },
            )
        }
        return json.optJSONObject("data") ?: throw TrackerException("empty response")
    }

    override suspend fun search(query: String): List<TrackSearchResult> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        val gql = """
            query (${'$'}search: String!) {
              mangas(search: ${'$'}search, limit: 25) {
                id name kind status score description
                poster { mainUrl }
                airedOn { date }
                personRoles { person { name } rolesEn }
                userRate { id chapters status score }
              }
            }
        """.trimIndent()
        val data = graphql(gql, JSONObject().put("search", q))
        val mangas = data.optJSONArray("mangas") ?: return emptyList()
        return buildList {
            for (i in 0 until mangas.length()) {
                val o = mangas.optJSONObject(i) ?: continue
                val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                val rate = o.optJSONObject("userRate")
                val authors = o.optJSONArray("personRoles")?.let { array ->
                    buildList {
                        for (j in 0 until array.length()) {
                            val role = array.optJSONObject(j) ?: continue
                            val roles = role.optJSONArray("rolesEn")?.let { r ->
                                (0 until r.length()).map { r.optString(it) }
                            }.orEmpty()
                            if (roles.any {
                                    it.contains("Story", true) ||
                                        it.contains("Art", true)
                                }
                            ) {
                                add(
                                    role.optJSONObject("person")
                                        ?.optString("name").orEmpty(),
                                )
                            }
                        }
                    }.filter { it.isNotBlank() }.distinct().joinToString(", ")
                }.orEmpty()
                add(
                    TrackSearchResult(
                        id = id,
                        title = o.optString("name"),
                        pictureUrl = o.optJSONObject("poster")
                            ?.optString("mainUrl")?.takeIf { it.isNotBlank() },
                        mediaType = o.optString("kind"),
                        publishingStatus = o.optString("status"),
                        mean = o.optDouble("score")
                            .takeIf { !it.isNaN() && it > 0 },
                        synopsis = o.optString("description")
                            .replace(Regex("\\[[^]]*]"), "").trim(),
                        authors = authors,
                        startDate = o.optJSONObject("airedOn")
                            ?.optString("date").orEmpty(),
                        listStatus = rate?.optString("status")?.let(::statusFrom),
                        listChapter = rate?.optInt("chapters") ?: 0,
                        listScore = (rate?.optInt("score") ?: 0).toDouble(),
                        listStartDate = "",
                        listFinishDate = "",
                    ),
                )
            }
        }
    }

    override suspend fun updateListStatus(entry: TrackEntry) {
        val status = when (entry.status) {
            TrackStatus.Reading -> "watching"
            TrackStatus.Complete -> "completed"
            TrackStatus.PlanToRead -> "planned"
        }
        val fields = JSONObject()
            .put("chapters", entry.chapter.coerceAtLeast(0))
            .put(
                "score",
                TrackerScore.normalize(entry.score).roundToInt().coerceIn(0, 10),
            )
            .put("status", status)
        // Existing entry id via GraphQL userRate.
        val entryId = runCatching {
            val data = graphql(
                "query (\$ids: String!) { mangas(ids: \$ids, limit: 1) " +
                    "{ userRate { id } } }",
                JSONObject().put("ids", entry.remoteId),
            )
            data.optJSONArray("mangas")?.optJSONObject(0)
                ?.optJSONObject("userRate")?.optString("id")
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
        if (entryId != null) {
            val payload = JSONObject().put("user_rate", fields)
            authed { token ->
                request("$BASE/api/v2/user_rates/$entryId", token)
                    .put(
                        payload.toString()
                            .toRequestBody("application/json".toMediaType()),
                    )
                    .build()
            }
        } else {
            val userId = whoami(TrackerStore.accessToken(service)).optLong("id")
            if (userId <= 0) throw TrackerException("empty user id")
            val payload = JSONObject().put(
                "user_rate",
                fields
                    .put("user_id", userId.toString())
                    .put(
                        "target_id",
                        entry.remoteId.toLongOrNull()
                            ?: throw TrackerException("invalid Shikimori id"),
                    )
                    .put("target_type", "Manga"),
            )
            authed { token ->
                request("$BASE/api/v2/user_rates", token)
                    .post(
                        payload.toString()
                            .toRequestBody("application/json".toMediaType()),
                    )
                    .build()
            }
        }
    }

    private fun statusFrom(value: String): TrackStatus? = when (value) {
        "watching", "rewatching", "on_hold" -> TrackStatus.Reading
        "completed" -> TrackStatus.Complete
        "planned" -> TrackStatus.PlanToRead
        else -> null
    }
}
