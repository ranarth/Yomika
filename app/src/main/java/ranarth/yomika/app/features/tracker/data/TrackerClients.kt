package ranarth.yomika.app.features.tracker.data

import android.net.Uri

/** MyAnimeList behind the common [TrackerClient] interface. */
object MalTrackerClient : TrackerClient {
    override val service = TrackerService.MyAnimeList

    override suspend fun search(query: String): List<TrackSearchResult> =
        MalApi.search(query)

    override suspend fun updateListStatus(entry: TrackEntry) =
        MalApi.updateListStatus(entry)

    override suspend fun refreshUsername(): String = MalApi.refreshUsername()

    override fun beginLogin(): String? = TrackerStore.beginLogin()

    override suspend fun handleAuthRedirect(uri: Uri): Result<String> =
        MalApi.handleAuthRedirect(uri)
}

/** Registers every non-MAL client; grows one service per slice. */
internal fun registerAllTrackerClients() {
    TrackerClients.register(AniListClient)
    TrackerClients.register(KitsuClient)
    TrackerClients.register(MangaUpdatesClient)
    TrackerClients.register(ShikimoriClient)
    TrackerClients.register(BangumiClient)
    TrackerClients.register(HikkaClient)
    TrackerClients.register(ComickClient)
    TrackerClients.register(MangaBakaClient)
}
