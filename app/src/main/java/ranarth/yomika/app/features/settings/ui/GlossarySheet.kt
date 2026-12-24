package ranarth.yomika.app.features.settings.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import ranarth.yomika.app.R
import ranarth.yomika.app.design.components.BookCover
import ranarth.yomika.app.features.library.data.LibraryDataProvider
import ranarth.yomika.app.features.library.domain.LibraryBook
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.app.features.settings.data.GlossaryTerm
import ranarth.yomika.uikit.AppBottomSheet
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruButton
import ranarth.yomika.uikit.MiruFilterChip
import ranarth.yomika.uikit.MiruSearchField
import ranarth.yomika.uikit.MiruIconButton
import ranarth.yomika.uikit.MiruRowDivider
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.MiruTextField

/**
 * Glossary editor. [bookUrl] null edits the global glossary (Global
 * translation settings); a book URL edits that book's own terms (Book
 * Tools), which win over global terms with the same source. A blank
 * replacement keeps the term exactly as written.
 */
@Composable
fun GlossarySheet(bookUrl: String?, onClose: () -> Unit) {
    val s = AppSettings
    var term by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    val terms = if (bookUrl == null) s.glossary else s.bookGlossary[bookUrl].orEmpty()

    fun save(next: List<GlossaryTerm>) {
        if (bookUrl == null) {
            s.glossary.clear()
            s.glossary.addAll(next)
        } else {
            s.setBookGlossary(bookUrl, next)
        }
    }

    AppBottomSheet(
        title = stringResource(R.string.st_glossary),
        description = stringResource(
            if (bookUrl == null) R.string.st_glossary_desc else R.string.st_glossary_book_desc,
        ),
        onClose = onClose,
    ) {
        Column {
            if (terms.isEmpty()) {
                Text(
                    text = stringResource(R.string.st_glossary_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalMiruExtraColors.current.muted,
                )
            }
            terms.forEachIndexed { index, item ->
                if (index > 0) MiruRowDivider()
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.source,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = item.target.ifBlank {
                                stringResource(R.string.st_glossary_keep)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalMiruExtraColors.current.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    MiruIconButton(
                        icon = Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.st_delete),
                        onClick = { save(terms - item) },
                    )
                }
            }
            Spacer(Modifier.height(MiruSpace.M))
            MiruTextField(
                value = term,
                onValueChange = { term = it },
                label = stringResource(R.string.st_glossary_term),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(MiruSpace.S))
            MiruTextField(
                value = replacement,
                onValueChange = { replacement = it },
                label = stringResource(R.string.st_glossary_replacement),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(MiruSpace.M))
            MiruButton(
                onClick = {
                    val source = term.trim()
                    if (source.isNotEmpty()) {
                        val next = terms.filterNot {
                            it.source.equals(source, ignoreCase = true)
                        } + GlossaryTerm(source, replacement.trim())
                        save(next)
                        term = ""
                        replacement = ""
                    }
                },
                enabled = term.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = MiruSpace.S),
            ) {
                Text(stringResource(R.string.st_glossary_add))
            }
        }
    }
}

private enum class GlossaryBookFilter { All, Local, Extra }

private fun LibraryBook.isLocalGlossaryBook(): Boolean =
    bookUrl.startsWith("local://", ignoreCase = true) ||
        installId.startsWith("local", ignoreCase = true) ||
        source.startsWith("local", ignoreCase = true)

/**
 * Book Glossary Manager: every library book (local imports and extra
 * sources, novel/manga/video alike) with its per-book glossary term count.
 * Selecting a book opens the same [GlossarySheet] editor used from Book
 * Tools, backed by the same AppSettings.bookGlossary storage, so edits sync
 * both ways and per-book terms keep winning over the global glossary.
 */
@Composable
fun BookGlossaryManagerSheet(
    provider: LibraryDataProvider,
    onClose: () -> Unit,
    titleRes: Int = R.string.st_glossary_by_book,
    descriptionRes: Int = R.string.st_glossary_by_book_desc,
    countFmtRes: Int = R.string.st_glossary_count_fmt,
    countFor: (String) -> Int = { url -> AppSettings.bookGlossary[url]?.size ?: 0 },
    onSelectBook: ((LibraryBook) -> Unit)? = null,
) {
    val s = AppSettings
    var books by remember { mutableStateOf<List<LibraryBook>?>(null) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(GlossaryBookFilter.All) }
    var editing by remember { mutableStateOf<LibraryBook?>(null) }
    LaunchedEffect(provider) {
        books = runCatching { provider.books() }.getOrDefault(emptyList())
    }
    val all = books.orEmpty()
    val visible = all.filter { book ->
        (filter == GlossaryBookFilter.All ||
            (filter == GlossaryBookFilter.Local) == book.isLocalGlossaryBook()) &&
            (query.isBlank() || book.title.contains(query.trim(), ignoreCase = true))
    }.sortedWith(
        compareByDescending<LibraryBook> { countFor(it.bookUrl) }
            .thenBy { it.title.lowercase() },
    )

    AppBottomSheet(
        title = stringResource(titleRes),
        description = stringResource(descriptionRes),
        onClose = onClose,
    ) {
        Column {
            MiruSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.st_glossary_search_books),
                onClear = { query = "" },
                clearContentDescription = stringResource(R.string.st_clear),
                pill = true,
            )
            Spacer(Modifier.height(MiruSpace.S))
            Row(horizontalArrangement = Arrangement.spacedBy(MiruSpace.S)) {
                MiruFilterChip(
                    selected = filter == GlossaryBookFilter.All,
                    onClick = { filter = GlossaryBookFilter.All },
                    label = stringResource(R.string.st_glossary_filter_all),
                )
                MiruFilterChip(
                    selected = filter == GlossaryBookFilter.Local,
                    onClick = { filter = GlossaryBookFilter.Local },
                    label = stringResource(R.string.st_glossary_source_local),
                )
                MiruFilterChip(
                    selected = filter == GlossaryBookFilter.Extra,
                    onClick = { filter = GlossaryBookFilter.Extra },
                    label = stringResource(R.string.st_glossary_source_extra),
                )
            }
            Spacer(Modifier.height(MiruSpace.M))
            when {
                books == null -> Text(
                    text = stringResource(R.string.st_glossary_loading_books),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalMiruExtraColors.current.muted,
                )
                visible.isEmpty() -> Text(
                    text = stringResource(
                        if (all.isEmpty()) {
                            R.string.st_glossary_no_books
                        } else {
                            R.string.st_glossary_no_matching_books
                        },
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalMiruExtraColors.current.muted,
                )
                else -> visible.forEachIndexed { index, book ->
                    if (index > 0) MiruRowDivider()
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { if (onSelectBook != null) onSelectBook(book) else editing = book }
                            .padding(vertical = MiruSpace.S),
                    ) {
                        BookCover(
                            title = book.title,
                            coverUrl = book.coverUrl,
                            showInitial = book.coverUrl.isNullOrBlank(),
                            modifier = Modifier.size(width = 40.dp, height = 56.dp),
                        )
                        Spacer(Modifier.width(MiruSpace.M))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = book.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = stringResource(
                                    if (book.isLocalGlossaryBook()) {
                                        R.string.st_glossary_source_local
                                    } else {
                                        R.string.st_glossary_source_extra
                                    },
                                ) + " · " + book.sourceLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalMiruExtraColors.current.muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            text = stringResource(
                                countFmtRes,
                                countFor(book.bookUrl),
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalMiruExtraColors.current.accent,
                        )
                    }
                }
            }
        }
    }
    editing?.let { book ->
        GlossarySheet(bookUrl = book.bookUrl, onClose = { editing = null })
    }
}
