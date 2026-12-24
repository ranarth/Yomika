package ranarth.yomika.app.features.kotatsu.data

import android.content.Context
import ranarth.yomika.app.features.book.domain.BookChapter
import ranarth.yomika.app.features.book.domain.BookDetails
import ranarth.yomika.app.features.finder.domain.CatalogBook
import ranarth.yomika.app.features.finder.domain.CatalogFilters
import ranarth.yomika.app.features.finder.domain.CatalogPage
import ranarth.yomika.app.features.finder.domain.CatalogSort
import ranarth.yomika.app.features.finder.domain.CatalogSource
import ranarth.yomika.app.features.library.domain.ContentType
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.koitharu.kotatsu.parsers.MangaParser
import org.koitharu.kotatsu.parsers.model.Manga
import org.koitharu.kotatsu.parsers.model.MangaChapter
import org.koitharu.kotatsu.parsers.model.MangaListFilter
import org.koitharu.kotatsu.parsers.model.MangaParserSource
import org.koitharu.kotatsu.parsers.model.MangaState
import org.koitharu.kotatsu.parsers.model.SortOrder

/**
 * Minimal bridge from kotatsu-parsers to Yomika's Finder/book models.
 *
 * Kotatsu sources ride the ordinary catalogue pipeline under the id prefix
 * [ID_PREFIX] (e.g. `kotatsu:MANGADEX`), alongside the Lua plugins and OPDS
 * catalogs. Only English, Indonesian and multi-locale sources are listed;
 * the full enum has ~1250 entries and would flood Browse. Broken sources
 * are hidden.
 *
 * Book identity is the manga publicUrl. The [Manga] object a catalogue page
 * produced is cached in memory so getDetails/getPages receive the exact
 * relative url and id the parser expects; after process death a fallback
 * Manga is reconstructed from the publicUrl (most parsers resolve it).
 */
class KotatsuBridge(context: Context) {

    private val loaderContext = KotatsuLoaderContext(context)
    private val parsers = ConcurrentHashMap<MangaParserSource, MangaParser>()
    private val mangaCache = ConcurrentHashMap<String, Manga>()
    private val chapterCache = ConcurrentHashMap<String, List<MangaChapter>>()

    fun sources(pinned: Set<String>): List<CatalogSource> =
        MangaParserSource.entries
            .filter { !it.isBroken && it.locale in VISIBLE_LOCALES }
            .map { source ->
                CatalogSource(
                    id = idOf(source),
                    name = source.title,
                    language = source.locale.uppercase(),
                    type = ContentType.Manga,
                    version = "Kotatsu",
                    pinned = idOf(source) in pinned,
                )
            }

    fun isKotatsu(sourceId: String): Boolean = sourceOf(sourceId) != null

    fun sourceTitle(sourceId: String): String? = sourceOf(sourceId)?.title

    fun sourceLanguage(sourceId: String): String? =
        sourceOf(sourceId)?.locale?.takeIf { it.isNotBlank() }

    /** Site root for the Finder globe button; "" until the parser exists. */
    fun baseUrl(sourceId: String): String {
        val source = sourceOf(sourceId) ?: return ""
        val domain = parsers[source]?.domain ?: return ""
        return if (domain.startsWith("http")) domain else "https://$domain"
    }

    suspend fun page(sourceId: String, filters: CatalogFilters, page: Int): CatalogPage {
        val source = requireNotNull(sourceOf(sourceId)) { "not a kotatsu source: $sourceId" }
        val parser = parser(source)
        val order = sortOrder(parser, filters)
        val filter = MangaListFilter(
            query = filters.query.trim().takeIf { it.isNotEmpty() },
            states = if (filters.ongoingOnly) setOf(MangaState.ONGOING) else emptySet(),
        )
        // Kotatsu offsets are item offsets, not page numbers. Pages are
        // fetched in fixed-size windows; a short window means the end.
        val offset = (page - 1).coerceAtLeast(0) * PAGE_SIZE
        val list = withContext(Dispatchers.IO) { parser.getList(offset, order, filter) }
        list.forEach { mangaCache[it.publicUrl] = it }
        val books = list.map { it.toCatalogBook(sourceId) }
        return CatalogPage(books = books, hasMore = list.size >= PAGE_SIZE)
    }

    suspend fun search(sourceId: String, query: String): List<CatalogBook> =
        page(sourceId, CatalogFilters(query = query), page = 1).books.take(12)

    suspend fun bookDetails(sourceId: String, bookUrl: String): BookDetails? {
        val source = sourceOf(sourceId) ?: return null
        val details = fetchDetails(source, bookUrl) ?: return null
        val chapters = details.chapters.orEmpty()
        chapterCache[bookUrl] = chapters
        val bookChapters = chapters.toBookChapters()
        return BookDetails(
            bookUrl = bookUrl,
            title = details.title,
            source = source.title,
            installId = sourceId,
            author = details.authors.joinToString(", ").ifBlank { "Unknown" },
            originLanguage = source.locale.takeIf { it.isNotBlank() },
            contentType = ContentType.Manga,
            rating = if (details.hasRating) details.rating * 5f else 0f,
            ongoing = details.state == MangaState.ONGOING,
            status = details.state?.name?.lowercase()?.replaceFirstChar { it.uppercase() },
            updatedLabel = "",
            totalChapters = bookChapters.size,
            readCount = 0,
            readMinutes = 0,
            ttsMinutes = 0,
            inLibrary = false,
            shelfId = "",
            genres = details.tags.map { it.title },
            description = details.description.orEmpty(),
            sourceUrl = details.publicUrl,
            authUrl = null,
            chapters = bookChapters,
            reviews = emptyList(),
            coverUrl = details.largeCoverUrl ?: details.coverUrl,
            subtitle = details.altTitles.firstOrNull(),
        )
    }

    suspend fun chapters(sourceId: String, bookUrl: String): List<BookChapter> {
        chapterCache[bookUrl]?.let { return it.toBookChapters() }
        val source = sourceOf(sourceId) ?: return emptyList()
        val details = fetchDetails(source, bookUrl) ?: return emptyList()
        val chapters = details.chapters.orEmpty()
        chapterCache[bookUrl] = chapters
        return chapters.toBookChapters()
    }

    /** Direct page image URLs for one chapter (1-based index, oldest first). */
    suspend fun chapterPages(sourceId: String, bookUrl: String, chapterIndex: Int): List<String> {
        val source = sourceOf(sourceId) ?: return emptyList()
        if (chapterCache[bookUrl] == null) chapters(sourceId, bookUrl)
        val chapter = chapterCache[bookUrl]
            ?.sortedWith(chapterOrder)
            ?.getOrNull(chapterIndex - 1)
            ?: return emptyList()
        val parser = parser(source)
        return withContext(Dispatchers.IO) {
            parser.getPages(chapter).map { page -> parser.getPageUrl(page) }
        }
    }

    private suspend fun fetchDetails(source: MangaParserSource, bookUrl: String): Manga? {
        val seed = mangaCache[bookUrl] ?: Manga(
            id = bookUrl.hashCode().toLong(),
            title = "",
            altTitles = emptySet(),
            url = bookUrl,
            publicUrl = bookUrl,
            rating = 0f,
            contentRating = null,
            coverUrl = null,
            tags = emptySet(),
            state = null,
            authors = emptySet(),
            source = source,
        )
        val details = withContext(Dispatchers.IO) { parser(source).getDetails(seed) }
        mangaCache[bookUrl] = details
        return details
    }

    private fun parser(source: MangaParserSource): MangaParser =
        parsers.getOrPut(source) { loaderContext.newParserInstance(source) }

    private fun sortOrder(parser: MangaParser, filters: CatalogFilters): SortOrder {
        val wanted = when (filters.sort) {
            CatalogSort.Popular ->
                if (filters.descending) SortOrder.POPULARITY else SortOrder.POPULARITY_ASC
            CatalogSort.Latest ->
                if (filters.descending) SortOrder.UPDATED else SortOrder.UPDATED_ASC
            CatalogSort.Rating ->
                if (filters.descending) SortOrder.RATING else SortOrder.RATING_ASC
            CatalogSort.Title ->
                if (filters.descending) SortOrder.ALPHABETICAL_DESC else SortOrder.ALPHABETICAL
        }
        val available = parser.availableSortOrders
        return when {
            wanted in available -> wanted
            filters.query.isNotBlank() && SortOrder.RELEVANCE in available -> SortOrder.RELEVANCE
            SortOrder.POPULARITY in available -> SortOrder.POPULARITY
            else -> available.first()
        }
    }

    private fun Manga.toCatalogBook(sourceId: String): CatalogBook = CatalogBook(
        bookUrl = publicUrl,
        title = title,
        rating = if (hasRating) rating * 5f else 0f,
        chapters = chapters?.size ?: 0,
        genres = tags.map { it.title },
        ongoing = state == MangaState.ONGOING,
        coverUrl = coverUrl,
        installId = sourceId,
    )

    // Kotatsu chapter lists are usually newest-first; Yomika indexes from
    // the oldest chapter (1-based).
    private val chapterOrder: Comparator<MangaChapter> =
        compareBy<MangaChapter> { it.volume }
            .thenBy { if (it.number > 0f) it.number else Float.MAX_VALUE }
            .thenBy { it.uploadDate }

    private fun List<MangaChapter>.toBookChapters(): List<BookChapter> =
        sortedWith(chapterOrder).mapIndexed { i, chapter ->
            BookChapter(
                index = i + 1,
                title = chapter.title?.takeIf { it.isNotBlank() }
                    ?: buildString {
                        if (chapter.volume > 0) append("Vol ").append(chapter.volume).append(' ')
                        append("Chapter ")
                        append(chapter.numberString() ?: (i + 1).toString())
                    },
                isRead = false,
                downloaded = false,
                translated = false,
                downloading = false,
                url = chapter.url,
            )
        }

    companion object {
        const val ID_PREFIX = "kotatsu:"
        private const val PAGE_SIZE = 24
        private val VISIBLE_LOCALES = setOf("en", "id", "")

        fun idOf(source: MangaParserSource): String = ID_PREFIX + source.name

        fun sourceOf(sourceId: String): MangaParserSource? {
            if (!sourceId.startsWith(ID_PREFIX)) return null
            val name = sourceId.removePrefix(ID_PREFIX)
            return MangaParserSource.entries.firstOrNull { it.name == name }
        }

        fun isKotatsuId(sourceId: String?): Boolean =
            sourceId != null && sourceOf(sourceId) != null
    }
}

