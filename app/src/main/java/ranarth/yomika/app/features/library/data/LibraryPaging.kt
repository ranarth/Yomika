package ranarth.yomika.app.features.library.data

import ranarth.yomika.app.features.library.domain.ContentType
import ranarth.yomika.app.features.library.domain.LibraryBook
import ranarth.yomika.app.features.library.domain.LibrarySort
import ranarth.yomika.app.features.library.domain.SortDirection
import ranarth.yomika.data.library.LibraryContentType
import ranarth.yomika.data.library.LibraryGenreFacet

/** Opaque page position: SQL keyset for the library, bm25 offset for search. */
sealed interface LibraryPageCursor {
    data class Keyset(val value: ranarth.yomika.data.library.LibraryPageCursor) : LibraryPageCursor
    data class Search(val offset: Int) : LibraryPageCursor
}

/** One mapped page; [total] is null for filtered FTS search (no count query). */
data class LibraryPageSlice(
    val books: List<LibraryBook>,
    val nextCursor: LibraryPageCursor?,
    val hasMore: Boolean,
    val total: Int? = null,
)

data class LibraryPageFilters(
    // Empty = every shelf (the "All" tab).
    val shelfIds: Set<String> = emptySet(),
    val sources: Set<String> = emptySet(),
    val contentType: ContentType? = null,
    val genres: Set<String> = emptySet(),
)

data class LibraryShelfSummary(
    val shelfId: String,
    val bookCount: Int,
    val coverUrl: String?,
    val coverTitle: String?,
    // Representative book for the cover; lets the provider resolve the same
    // local-file precedence as the library rows.
    val coverBookId: Long? = null,
)

/**
 * The library list sort is SQL-side; FTS search stays bm25 relevance. The UI
 * uses this to hide the sort controls while a query is active, and the fake
 * provider uses it to mirror the same rule.
 */
internal fun sortAppliesToQuery(query: String): Boolean = query.trim().isEmpty()

internal fun LibraryPageFilters.toData(): ranarth.yomika.data.library.LibraryPageFilters =
    ranarth.yomika.data.library.LibraryPageFilters(
        shelfIds = shelfIds,
        sources = sources,
        contentType = contentType?.toData(),
        genres = genres,
    )

internal fun ContentType.toData(): LibraryContentType = when (this) {
    ContentType.Novel -> LibraryContentType.Novel
    ContentType.Manga -> LibraryContentType.Manga
    ContentType.Video -> LibraryContentType.Video
    ContentType.Audio -> LibraryContentType.Audio
}

internal fun LibrarySort.toData(): ranarth.yomika.data.library.LibrarySort = when (this) {
    LibrarySort.LastRead -> ranarth.yomika.data.library.LibrarySort.LastRead
    LibrarySort.LastUpdate -> ranarth.yomika.data.library.LibrarySort.LastUpdate
    LibrarySort.Added -> ranarth.yomika.data.library.LibrarySort.Added
    LibrarySort.Title -> ranarth.yomika.data.library.LibrarySort.Title
    LibrarySort.Unread -> ranarth.yomika.data.library.LibrarySort.Unread
}

internal fun SortDirection.toData(): ranarth.yomika.data.library.LibrarySortDirection = when (this) {
    SortDirection.Asc -> ranarth.yomika.data.library.LibrarySortDirection.Asc
    SortDirection.Desc -> ranarth.yomika.data.library.LibrarySortDirection.Desc
}

/** Library page size used by the screen and the provider default. */
const val LibraryPageSize = 60

/**
 * Picked chips are genre keys; SQL matches the stored spellings, so a key
 * expands to every variant its facet reported. A key without a loaded facet
 * (facets not fetched yet, or a stale selection) is passed through unchanged.
 */
internal fun expandGenreKeys(
    keys: Set<String>,
    facets: List<LibraryGenreFacet>,
): Set<String> {
    if (keys.isEmpty()) return emptySet()
    val variants = facets.associate { it.key to it.variants }
    return keys.flatMapTo(LinkedHashSet()) { key -> variants[key] ?: listOf(key) }
}

/**
 * Drops selections that no longer exist in a loaded facet list. Without it a
 * saved genre key outlives its books (or a source id its plugin) and keeps
 * binding, so the list stays empty while no chip is visible to undo it.
 * Returns the same instance when nothing is missing, so the caller can skip
 * the state write; an empty [available] means "nothing loaded" and never
 * prunes — callers gate on a real facet answer.
 */
internal fun <T> pruneMissing(selected: Set<T>, available: Set<T>): Set<T> {
    if (available.isEmpty() && selected.isNotEmpty()) return selected
    return if (selected.all { it in available }) {
        selected
    } else {
        selected.filterTo(LinkedHashSet()) { it in available }
    }
}
