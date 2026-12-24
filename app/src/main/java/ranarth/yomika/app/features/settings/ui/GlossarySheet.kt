package ranarth.yomika.app.features.settings.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ranarth.yomika.app.R
import ranarth.yomika.app.design.components.BookCover
import ranarth.yomika.app.features.library.data.LibraryDataProvider
import ranarth.yomika.app.features.library.domain.LibraryBook
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.app.features.settings.data.GlossaryTerm
import ranarth.yomika.uikit.AppBottomSheet
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruButton
import ranarth.yomika.uikit.MiruButtonStyle
import ranarth.yomika.uikit.MiruCard
import ranarth.yomika.uikit.MiruFilterChip
import ranarth.yomika.uikit.MiruIconButton
import ranarth.yomika.uikit.MiruRowDivider
import ranarth.yomika.uikit.MiruSearchField
import ranarth.yomika.uikit.MiruSegmentedTabs
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.MiruTextField

// Glossary management: one storage (AppSettings.glossary global +
// AppSettings.bookGlossary per bookUrl) behind every view — bottom sheet,
// book full page and global manager — so edits sync everywhere and per-book
// terms keep winning over global. Blank target = preserve as is.

private fun termsFor(bookUrl: String?): List<GlossaryTerm> =
    if (bookUrl == null) AppSettings.glossary.toList()
    else AppSettings.bookGlossary[bookUrl].orEmpty()

private fun saveTerms(bookUrl: String?, next: List<GlossaryTerm>) {
    if (bookUrl == null) {
        AppSettings.glossary.clear()
        AppSettings.glossary.addAll(next)
    } else {
        AppSettings.setBookGlossary(bookUrl, next)
    }
}

private fun GlossaryTerm.matches(query: String): Boolean {
    val q = query.trim()
    return q.isEmpty() || source.contains(q, true) || target.contains(q, true) ||
        note.contains(q, true)
}

private fun pairLabel(term: GlossaryTerm): String {
    val src = term.sourceLang.ifBlank { AppSettings.globalSource }
    val dst = term.targetLang.ifBlank { AppSettings.globalTarget }
    if (src.isBlank() && dst.isBlank()) return ""
    return "${src.ifBlank { "Auto" }.uppercase()} → ${dst.ifBlank { "?" }.uppercase()}"
}


/** Scaffold padding is vertical only; glossary pages own the 16dp side inset
 *  (same as SettingsPage) so cards align with the shell header. */
private fun glossaryPagePadding(padding: PaddingValues) = PaddingValues(
    start = MiruSpace.L,
    end = MiruSpace.L,
    top = padding.calculateTopPadding() + MiruSpace.Xs,
    bottom = padding.calculateBottomPadding() + MiruSpace.Xl,
)

@Composable
private fun GlossaryBadge(text: String, filled: Boolean = false) {
    val extra = LocalMiruExtraColors.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(percent = 50))
            .background(
                if (filled) extra.accent
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .padding(horizontal = MiruSpace.S, vertical = MiruSpace.Xxs),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (filled) extra.onAccent else extra.muted,
            maxLines = 1,
        )
    }
}

private fun langName(code: String): String =
    if (code.isBlank()) "Auto" else uiLanguageName(code)

private fun pairNames(): String =
    langName(AppSettings.globalSource) + " → " +
        if (AppSettings.globalTarget.isBlank()) "—"
        else langName(AppSettings.globalTarget)

@Composable
private fun TermCard(
    term: GlossaryTerm,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    MiruCard(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(MiruSpace.L),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(
                text = term.source + "  →  " + term.target.ifBlank { term.source },
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            pairLabel(term).takeIf { it.isNotEmpty() }?.let { GlossaryBadge(it) }
        }
        if (term.note.isNotBlank()) {
            Spacer(Modifier.height(MiruSpace.Xs))
            Text(
                text = term.note,
                style = MaterialTheme.typography.bodyMedium,
                color = LocalMiruExtraColors.current.muted,
            )
        }
        Spacer(Modifier.height(MiruSpace.M))
        MiruRowDivider()
        Spacer(Modifier.height(MiruSpace.S))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GlossaryBadge(
                stringResource(
                    if (term.preserveAsIs) R.string.st_glossary_keep
                    else R.string.st_glossary_custom,
                ),
                filled = term.preserveAsIs,
            )
            if (term.caseSensitive) {
                Spacer(Modifier.width(MiruSpace.S))
                GlossaryBadge("Aa  " + stringResource(R.string.st_glossary_case))
            }
            Spacer(Modifier.weight(1f))
            MiruIconButton(
                icon = Icons.Outlined.Edit,
                contentDescription = stringResource(R.string.st_glossary_edit),
                onClick = onEdit,
            )
            MiruIconButton(
                icon = Icons.Outlined.Delete,
                contentDescription = stringResource(R.string.st_delete),
                onClick = onDelete,
            )
        }
    }
}

/** Add/edit modal; scope switch only when a book scope exists. */
@Composable
private fun GlossaryTermEditorSheet(
    bookUrl: String?,
    initial: GlossaryTerm?,
    onClose: () -> Unit,
) {
    var scopeBook by remember { mutableStateOf(bookUrl != null) }
    var source by remember { mutableStateOf(initial?.source.orEmpty()) }
    var target by remember { mutableStateOf(initial?.target.orEmpty()) }
    var preserve by remember { mutableStateOf(initial?.preserveAsIs ?: true) }
    var caseSensitive by remember { mutableStateOf(initial?.caseSensitive ?: false) }
    var note by remember { mutableStateOf(initial?.note.orEmpty()) }
    var sourceLang by remember {
        mutableStateOf(initial?.sourceLang?.ifBlank { AppSettings.globalSource }
            ?: AppSettings.globalSource)
    }
    var targetLang by remember {
        mutableStateOf(initial?.targetLang?.ifBlank { AppSettings.globalTarget }
            ?: AppSettings.globalTarget)
    }
    val scopeUrl = if (scopeBook) bookUrl else null
    val duplicate = source.isNotBlank() && termsFor(scopeUrl).any {
        it !== initial && it.source.equals(source.trim(), ignoreCase = !caseSensitive) &&
            (initial == null || it.source != initial.source)
    }
    AppBottomSheet(
        title = stringResource(
            if (initial == null) R.string.st_glossary_add else R.string.st_glossary_edit,
        ),
        description = stringResource(R.string.st_glossary_desc),
        onClose = onClose,
    ) {
        Column {
            if (bookUrl != null) {
                MiruSegmentedTabs(
                    labels = listOf(
                        stringResource(R.string.st_glossary_this_book),
                        stringResource(R.string.st_glossary_global_tab),
                    ),
                    selectedIndex = if (scopeBook) 0 else 1,
                    onSelect = { scopeBook = it == 0 },
                )
                Spacer(Modifier.height(MiruSpace.M))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(MiruSpace.S)) {
                MiruTextField(
                    value = sourceLang,
                    onValueChange = { sourceLang = it.trim().lowercase() },
                    label = stringResource(R.string.st_glossary_source_lang),
                    modifier = Modifier.weight(1f),
                )
                MiruTextField(
                    value = targetLang,
                    onValueChange = { targetLang = it.trim().lowercase() },
                    label = stringResource(R.string.st_glossary_target_lang),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(MiruSpace.S))
            MiruTextField(
                value = source,
                onValueChange = { source = it },
                label = stringResource(R.string.st_glossary_term),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(MiruSpace.S))
            MiruTextField(
                value = target,
                onValueChange = { target = it; if (it.isNotBlank()) preserve = false },
                label = stringResource(R.string.st_glossary_replacement),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(MiruSpace.S))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.st_glossary_keep),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Switch(checked = preserve, onCheckedChange = { preserve = it })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.st_glossary_case),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Switch(checked = caseSensitive, onCheckedChange = { caseSensitive = it })
            }
            MiruTextField(
                value = note,
                onValueChange = { note = it },
                label = stringResource(R.string.st_glossary_note),
                modifier = Modifier.fillMaxWidth(),
            )
            if (duplicate) {
                Spacer(Modifier.height(MiruSpace.S))
                Text(
                    text = stringResource(R.string.st_glossary_duplicate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Spacer(Modifier.height(MiruSpace.M))
            MiruButton(
                onClick = {
                    val term = GlossaryTerm(
                        source = source.trim(),
                        target = if (preserve) "" else target.trim(),
                        caseSensitive = caseSensitive,
                        note = note.trim(),
                        sourceLang = sourceLang,
                        targetLang = targetLang,
                    )
                    // Remove the edited original from its old scope first.
                    if (initial != null) {
                        saveTerms(bookUrl, termsFor(bookUrl) - initial)
                        if (bookUrl != null) saveTerms(null, termsFor(null) - initial)
                    }
                    val next = termsFor(scopeUrl).filterNot {
                        it.source.equals(term.source, ignoreCase = !term.caseSensitive)
                    } + term
                    saveTerms(scopeUrl, next)
                    onClose()
                },
                enabled = source.isNotBlank() && !duplicate,
                style = MiruButtonStyle.Primary,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(stringResource(R.string.st_glossary_save))
            }
        }
    }
}

private enum class TermFilter { All, Keep, Custom }

@Composable
private fun TermList(
    bookUrl: String?,
    query: String,
    filter: TermFilter = TermFilter.All,
) {
    var editing by remember { mutableStateOf<GlossaryTerm?>(null) }
    val terms = termsFor(bookUrl).filter {
        it.matches(query) && when (filter) {
            TermFilter.All -> true
            TermFilter.Keep -> it.preserveAsIs
            TermFilter.Custom -> !it.preserveAsIs
        }
    }
    if (terms.isEmpty()) {
        Text(
            text = stringResource(R.string.st_glossary_empty),
            style = MaterialTheme.typography.bodyMedium,
            color = LocalMiruExtraColors.current.muted,
        )
    }
    terms.forEach { term ->
        TermCard(
            term = term,
            onEdit = { editing = term },
            onDelete = { saveTerms(bookUrl, termsFor(bookUrl) - term) },
        )
        Spacer(Modifier.height(MiruSpace.S))
    }
    editing?.let {
        GlossaryTermEditorSheet(bookUrl, it, onClose = { editing = null })
    }
}

/**
 * Quick-access bottom sheet (book info / global settings): tabs for this
 * book vs global, search, add, CSV import, expand to full page.
 */
@Composable
fun GlossarySheet(
    bookUrl: String?,
    onClose: () -> Unit,
    onExpand: (() -> Unit)? = null,
) {
    var tabBook by remember { mutableStateOf(bookUrl != null) }
    var query by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    val scopeUrl = if (tabBook) bookUrl else null
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri != null) scope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()
                        ?.readLines().orEmpty()
                }.getOrDefault(emptyList())
            }.mapNotNull { line ->
                val parts = line.split(",", ";", "\t").map { it.trim().trim('"') }
                if (parts.isEmpty() || parts[0].isBlank() ||
                    parts[0].equals("source", true)
                ) null else GlossaryTerm(parts[0], parts.getOrElse(1) { "" },
                    note = parts.getOrElse(2) { "" })
            }
            if (imported.isNotEmpty()) {
                val merged = termsFor(scopeUrl).toMutableList()
                imported.forEach { term ->
                    merged.removeAll { it.source.equals(term.source, true) }
                    merged += term
                }
                saveTerms(scopeUrl, merged)
            }
        }
    }
    AppBottomSheet(
        title = stringResource(R.string.st_glossary),
        description = stringResource(
            if (bookUrl == null) R.string.st_glossary_desc
            else R.string.st_glossary_book_desc,
        ),
        onClose = onClose,
        headerAction = if (onExpand != null) {
            {
                MiruIconButton(
                    icon = Icons.Outlined.OpenInFull,
                    contentDescription = stringResource(R.string.st_glossary_expand),
                    onClick = onExpand,
                )
            }
        } else null,
    ) {
        Column {
            if (bookUrl != null) {
                MiruSegmentedTabs(
                    labels = listOf(
                        stringResource(R.string.st_glossary_this_book) +
                            " (${termsFor(bookUrl).size})",
                        stringResource(R.string.st_glossary_global_tab) +
                            " (${termsFor(null).size})",
                    ),
                    selectedIndex = if (tabBook) 0 else 1,
                    onSelect = { tabBook = it == 0 },
                )
                Spacer(Modifier.height(MiruSpace.M))
            }
            MiruSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.st_glossary_search_terms),
                onClear = { query = "" },
                clearContentDescription = stringResource(R.string.st_clear),
                pill = true,
            )
            Spacer(Modifier.height(MiruSpace.M))
            TermList(scopeUrl, query)
            Spacer(Modifier.height(MiruSpace.S))
            Row(horizontalArrangement = Arrangement.spacedBy(MiruSpace.S)) {
                MiruButton(
                    onClick = { adding = true },
                    style = MiruButtonStyle.Primary,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.st_glossary_add)) }
                MiruButton(
                    onClick = { csvLauncher.launch(arrayOf("text/*")) },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(R.string.st_glossary_import_csv)) }
            }
        }
    }
    if (adding) {
        GlossaryTermEditorSheet(scopeUrl, null, onClose = { adding = false })
    }
}

private fun LibraryBook.isLocalGlossaryBook(): Boolean =
    bookUrl.startsWith("local://", ignoreCase = true) ||
        installId.startsWith("local", ignoreCase = true) ||
        source.startsWith("local", ignoreCase = true)

@Composable
private fun BookRow(
    book: LibraryBook,
    count: Int,
    expanded: Boolean?,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick)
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
                    if (book.isLocalGlossaryBook()) R.string.st_glossary_source_local
                    else R.string.st_glossary_source_extra,
                ) + " · " + book.sourceLabel,
                style = MaterialTheme.typography.bodySmall,
                color = LocalMiruExtraColors.current.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(MiruSpace.Xs))
            Row(horizontalArrangement = Arrangement.spacedBy(MiruSpace.S)) {
                GlossaryBadge(
                    stringResource(R.string.st_glossary_count_fmt, count),
                    filled = count > 0,
                )
                GlossaryBadge(pairLabel(GlossaryTerm("", "")).ifBlank {
                    AppSettings.globalSource.ifBlank { "Auto" }.uppercase() +
                        " → " + AppSettings.globalTarget.ifBlank { "—" }.uppercase()
                })
            }
        }
        if (expanded != null) {
            MiruIconButton(
                icon = if (expanded) Icons.Outlined.ExpandLess
                else Icons.AutoMirrored.Outlined.KeyboardArrowRight,
                contentDescription = stringResource(R.string.st_glossary_by_book),
                onClick = onClick,
            )
        }
    }
}

private enum class GlossaryBookFilter { All, Local, Extra }

/** Book list sheet (also reused by Regex Rules by Book). */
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
                MiruFilterChip(filter == GlossaryBookFilter.All,
                    { filter = GlossaryBookFilter.All },
                    stringResource(R.string.st_glossary_filter_all))
                MiruFilterChip(filter == GlossaryBookFilter.Local,
                    { filter = GlossaryBookFilter.Local },
                    stringResource(R.string.st_glossary_source_local))
                MiruFilterChip(filter == GlossaryBookFilter.Extra,
                    { filter = GlossaryBookFilter.Extra },
                    stringResource(R.string.st_glossary_source_extra))
            }
            Spacer(Modifier.height(MiruSpace.M))
            when {
                books == null -> Text(
                    stringResource(R.string.st_glossary_loading_books),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalMiruExtraColors.current.muted,
                )
                visible.isEmpty() -> Text(
                    stringResource(
                        if (all.isEmpty()) R.string.st_glossary_no_books
                        else R.string.st_glossary_no_matching_books,
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalMiruExtraColors.current.muted,
                )
                else -> visible.forEachIndexed { index, book ->
                    if (index > 0) MiruRowDivider()
                    BookRow(book, countFor(book.bookUrl), expanded = null) {
                        if (onSelectBook != null) onSelectBook(book) else editing = book
                    }
                }
            }
        }
    }
    editing?.let { book ->
        GlossarySheet(bookUrl = book.bookUrl, onClose = { editing = null })
    }
}

/**
 * Global Glossary Manager full page: active pair, search across books and
 * terms, Semua/Global/Per Buku tabs, global terms, expandable book cards.
 * Structure follows the Stitch reference; all colors/type are Yomika theme.
 */
@Composable
fun GlobalGlossaryManagerScreen(
    contentPadding: PaddingValues,
    provider: LibraryDataProvider,
    onOpenBook: (LibraryBook) -> Unit,
) {
    var books by remember { mutableStateOf<List<LibraryBook>?>(null) }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) } // 0 all, 1 global, 2 per book
    var expandedUrl by remember { mutableStateOf<String?>(null) }
    var addingGlobal by remember { mutableStateOf(false) }
    var showAllGlobal by remember { mutableStateOf(false) }
    LaunchedEffect(provider) {
        books = runCatching { provider.books() }.getOrDefault(emptyList())
    }
    val q = query.trim()
    val globalTerms = termsFor(null).filter { it.matches(q) }
    val visibleGlobal = if (showAllGlobal || q.isNotEmpty()) globalTerms
        else globalTerms.take(3)
    val visibleBooks = books.orEmpty().filter { book ->
        q.isEmpty() || book.title.contains(q, true) ||
            termsFor(book.bookUrl).any { it.matches(q) }
    }.sortedWith(
        compareByDescending<LibraryBook> { termsFor(it.bookUrl).size }
            .thenBy { it.title.lowercase() },
    )
    val perBookTotal = visibleBooks.sumOf { termsFor(it.bookUrl).size }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = glossaryPagePadding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(MiruSpace.M),
    ) {
        item {
            MiruCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(MiruSpace.L),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.st_glossary_active_pair)
                                .uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = LocalMiruExtraColors.current.muted,
                        )
                        Spacer(Modifier.height(MiruSpace.Xs))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.Translate,
                                contentDescription = null,
                                tint = LocalMiruExtraColors.current.accent,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.width(MiruSpace.S))
                            Text(
                                text = pairNames(),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    GlossaryBadge(
                        stringResource(R.string.st_glossary_active),
                        filled = true,
                    )
                }
            }
        }
        item {
            MiruSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.st_glossary_search_all),
                onClear = { query = "" },
                clearContentDescription = stringResource(R.string.st_clear),
                pill = true,
            )
        }
        item {
            MiruSegmentedTabs(
                labels = listOf(
                    stringResource(R.string.st_glossary_filter_all),
                    stringResource(R.string.st_glossary_global_tab) +
                        " (${termsFor(null).size})",
                    stringResource(R.string.st_glossary_per_book_tab) +
                        " (${visibleBooks.size})",
                ),
                selectedIndex = tab,
                onSelect = { tab = it },
            )
        }
        if (tab != 2) {
            item {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Public,
                            contentDescription = null,
                            tint = LocalMiruExtraColors.current.accent,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(MiruSpace.S))
                        Text(
                            text = stringResource(R.string.st_glossary_global_section),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        MiruButton(onClick = { addingGlobal = true },
                            style = MiruButtonStyle.Primary) {
                            Icon(
                                Icons.Outlined.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(MiruSpace.Xs))
                            Text(stringResource(R.string.st_glossary_add_global))
                        }
                    }
                    Spacer(Modifier.height(MiruSpace.Xs))
                    Text(
                        text = stringResource(R.string.st_glossary_global_section_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalMiruExtraColors.current.muted,
                    )
                }
            }
            if (globalTerms.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.st_glossary_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalMiruExtraColors.current.muted,
                    )
                }
            }
            items(visibleGlobal, key = { "g:" + it.source + it.caseSensitive }) { term ->
                var editing by remember(term) { mutableStateOf(false) }
                TermCard(term, onEdit = { editing = true },
                    onDelete = { saveTerms(null, termsFor(null) - term) })
                if (editing) GlossaryTermEditorSheet(null, term) { editing = false }
            }
            if (!showAllGlobal && q.isEmpty() && globalTerms.size > 3) {
                item {
                    MiruCard(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { showAllGlobal = true },
                    ) {
                        Text(
                            text = stringResource(
                                R.string.st_glossary_view_all_fmt, globalTerms.size,
                            ) + "  ›",
                            style = MaterialTheme.typography.bodyMedium,
                            color = LocalMiruExtraColors.current.accent,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
        if (tab != 1) {
            item {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.MenuBook,
                            contentDescription = null,
                            tint = LocalMiruExtraColors.current.accent,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(MiruSpace.S))
                        Text(
                            text = stringResource(R.string.st_glossary_per_book_section) +
                                " (${visibleBooks.size})",
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = stringResource(
                                R.string.st_glossary_total_fmt, perBookTotal,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = LocalMiruExtraColors.current.muted,
                        )
                    }
                    Spacer(Modifier.height(MiruSpace.Xs))
                    Text(
                        text = stringResource(R.string.st_glossary_per_book_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = LocalMiruExtraColors.current.muted,
                    )
                }
            }
            if (books == null) {
                item { Text(stringResource(R.string.st_glossary_loading_books)) }
            } else if (visibleBooks.isEmpty()) {
                item {
                    Text(
                        stringResource(R.string.st_glossary_no_matching_books),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalMiruExtraColors.current.muted,
                    )
                }
            }
            items(visibleBooks, key = { it.bookUrl }) { book ->
                val expanded = expandedUrl == book.bookUrl
                val bookTerms = termsFor(book.bookUrl).filter { it.matches(q) }
                MiruCard(
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(MiruSpace.L),
                ) {
                    BookRow(book, termsFor(book.bookUrl).size, expanded) {
                        expandedUrl = if (expanded) null else book.bookUrl
                    }
                    if (expanded) {
                        Spacer(Modifier.height(MiruSpace.S))
                        MiruRowDivider()
                        Spacer(Modifier.height(MiruSpace.S))
                        if (bookTerms.isEmpty()) {
                            Text(
                                stringResource(R.string.st_glossary_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = LocalMiruExtraColors.current.muted,
                            )
                        }
                        bookTerms.take(5).forEach { term ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = term.source + " → " +
                                        term.target.ifBlank { term.source },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = stringResource(
                                        if (term.preserveAsIs) R.string.st_glossary_keep
                                        else R.string.st_glossary_custom,
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LocalMiruExtraColors.current.muted,
                                )
                            }
                            Spacer(Modifier.height(MiruSpace.Xs))
                        }
                        Spacer(Modifier.height(MiruSpace.S))
                        Row {
                            Spacer(Modifier.weight(1f))
                            Text(
                                text = stringResource(
                                    R.string.st_glossary_manage_count_fmt,
                                    termsFor(book.bookUrl).size,
                                ) + "  ›",
                                style = MaterialTheme.typography.bodyMedium,
                                color = LocalMiruExtraColors.current.accent,
                                modifier = Modifier.clickable { onOpenBook(book) }
                                    .padding(vertical = MiruSpace.Xs),
                            )
                        }
                    }
                }
            }
        }
    }
    if (addingGlobal) {
        GlossaryTermEditorSheet(null, null, onClose = { addingGlobal = false })
    }
}

/** Edit the active global pair (codes) from the book glossary page. */
@Composable
private fun PairEditorSheet(onClose: () -> Unit) {
    var source by remember { mutableStateOf(AppSettings.globalSource) }
    var target by remember { mutableStateOf(AppSettings.globalTarget) }
    AppBottomSheet(
        title = stringResource(R.string.st_glossary_change_pair),
        description = stringResource(R.string.st_glossary_active_pair),
        onClose = onClose,
    ) {
        Column {
            Row(horizontalArrangement = Arrangement.spacedBy(MiruSpace.S)) {
                MiruTextField(
                    value = source,
                    onValueChange = { source = it.trim().lowercase() },
                    label = stringResource(R.string.st_glossary_source_lang),
                    modifier = Modifier.weight(1f),
                )
                MiruTextField(
                    value = target,
                    onValueChange = { target = it.trim().lowercase() },
                    label = stringResource(R.string.st_glossary_target_lang),
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(MiruSpace.M))
            MiruButton(
                onClick = {
                    AppSettings.globalSource = source
                    AppSettings.globalTarget = target
                    onClose()
                },
                style = MiruButtonStyle.Primary,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.st_glossary_save)) }
        }
    }
}

/** Book-specific glossary full page. */
@Composable
fun BookGlossaryScreen(
    contentPadding: PaddingValues,
    bookUrl: String,
    bookTitle: String,
) {
    var tabBook by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(TermFilter.All) }
    var adding by remember { mutableStateOf(false) }
    var pairEditing by remember { mutableStateOf(false) }
    val scopeUrl = if (tabBook) bookUrl else null
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = glossaryPagePadding(contentPadding),
        verticalArrangement = Arrangement.spacedBy(MiruSpace.M),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.st_glossary),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = bookTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalMiruExtraColors.current.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                MiruButton(onClick = { adding = true },
                    style = MiruButtonStyle.Primary) {
                    Icon(
                        Icons.Outlined.Add,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(MiruSpace.Xs))
                    Text(stringResource(R.string.st_glossary_add_short))
                }
            }
        }
        item {
            MiruCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(MiruSpace.L),
            ) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = LocalMiruExtraColors.current.accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(MiruSpace.M))
                    Text(
                        text = stringResource(R.string.st_glossary_priority),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        item {
            MiruSegmentedTabs(
                labels = listOf(
                    stringResource(R.string.st_glossary_this_book) +
                        " (${termsFor(bookUrl).size})",
                    stringResource(R.string.st_glossary_global_tab) +
                        " (${termsFor(null).size})",
                ),
                selectedIndex = if (tabBook) 0 else 1,
                onSelect = { tabBook = it == 0 },
            )
        }
        item {
            MiruCard(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(MiruSpace.L),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GlossaryBadge(
                        langName(AppSettings.globalSource) +
                            if (AppSettings.globalSource.isBlank()) ""
                            else " (${AppSettings.globalSource.uppercase()})",
                    )
                    Spacer(Modifier.width(MiruSpace.S))
                    Icon(
                        Icons.Outlined.Language,
                        contentDescription = null,
                        tint = LocalMiruExtraColors.current.muted,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(MiruSpace.S))
                    GlossaryBadge(
                        if (AppSettings.globalTarget.isBlank()) "—"
                        else langName(AppSettings.globalTarget) +
                            " (${AppSettings.globalTarget.uppercase()})",
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = stringResource(R.string.st_glossary_change_pair),
                        style = MaterialTheme.typography.bodyMedium,
                        color = LocalMiruExtraColors.current.accent,
                        modifier = Modifier.clickable { pairEditing = true }
                            .padding(vertical = MiruSpace.Xs),
                    )
                }
            }
        }
        item {
            MiruSearchField(
                value = query,
                onValueChange = { query = it },
                placeholder = stringResource(R.string.st_glossary_search_terms),
                onClear = { query = "" },
                clearContentDescription = stringResource(R.string.st_clear),
                pill = true,
            )
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(MiruSpace.S)) {
                MiruFilterChip(filter == TermFilter.All, { filter = TermFilter.All },
                    stringResource(R.string.st_glossary_filter_all))
                MiruFilterChip(filter == TermFilter.Keep, { filter = TermFilter.Keep },
                    stringResource(R.string.st_glossary_keep))
                MiruFilterChip(filter == TermFilter.Custom, { filter = TermFilter.Custom },
                    stringResource(R.string.st_glossary_custom))
            }
        }
        item {
            TermList(scopeUrl, query, filter)
        }
    }
    if (adding) {
        GlossaryTermEditorSheet(scopeUrl, null, onClose = { adding = false })
    }
    if (pairEditing) PairEditorSheet { pairEditing = false }
}
