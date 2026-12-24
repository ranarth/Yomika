package ranarth.yomika.app.shell

import ranarth.yomika.app.features.book.data.BookDataProvider
import ranarth.yomika.app.features.library.data.LibraryBookRefreshPort
import ranarth.yomika.app.features.library.data.RefreshResult
import ranarth.yomika.core.api.Outcome

/** Composition-root adapter: the shell may import both features. */
class BookRefreshPortAdapter(
    private val provider: BookDataProvider,
) : LibraryBookRefreshPort {
    override suspend fun refreshChapterCount(bookUrl: String): Int? =
        refreshChapterCountResult(bookUrl).count

    override suspend fun refreshChapterCountResult(bookUrl: String): RefreshResult =
        when (val outcome = provider.refreshChapterCountOutcome(bookUrl)) {
            is Outcome.Ok -> RefreshResult(count = outcome.value)
            is Outcome.Err -> RefreshResult(
                count = null,
                error = outcome.error as? ranarth.yomika.core.api.PluginError,
            )
        }

    override suspend fun refreshChapterCountResult(
        bookUrl: String,
        lastPage: Int?,
    ): RefreshResult = when (val outcome = provider.refreshChapterCountOutcome(bookUrl, lastPage)) {
        is Outcome.Ok -> RefreshResult(
            count = outcome.value?.count,
            added = outcome.value?.added ?: 0,
        )
        is Outcome.Err -> RefreshResult(
            count = null,
            error = outcome.error as? ranarth.yomika.core.api.PluginError,
        )
    }

    override suspend fun chapterListHash(bookUrl: String): String? =
        provider.chapterListHash(bookUrl)
}
