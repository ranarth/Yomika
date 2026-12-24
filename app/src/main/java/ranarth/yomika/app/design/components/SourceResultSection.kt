package ranarth.yomika.app.design.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import ranarth.yomika.app.R
import ranarth.yomika.app.features.finder.domain.CatalogBook
import ranarth.yomika.uikit.MiruMembershipBadge
import ranarth.yomika.uikit.MiruSectionCard
import ranarth.yomika.uikit.MiruSize
import ranarth.yomika.uikit.MiruSpace

/**
 * ONE source section for search results: global search and the migration
 * results render the same surface, the same one-line header with the count
 * and the same compact tiles. Only the data mapping differs.
 */
@Composable
fun SourceResultSection(
    name: String,
    count: Int,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    MiruSectionCard(
        modifier = modifier,
        title = stringResource(R.string.source_count_fmt, name, count),
        actionLabel = actionLabel,
        onAction = onAction,
        // Tiles start on the header's column, not 8dp left of it.
        contentPadding = PaddingValues(
            horizontal = MiruSpace.L,
            vertical = MiruSpace.Xs,
        ),
        compact = true,
    ) {
        content()
    }
}

/**
 * The result tile of both search surfaces: one compact column, the title on
 * the cover. The width follows the font scale so the title keeps its lines.
 */
@Composable
fun SearchResultTile(
    book: CatalogBook,
    inLibrary: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    selectionMode: Boolean = false,
    membership: MiruMembershipBadge? = null,
    translatedTitle: String? = null,
) {
    val width = MiruSize.TileCompact * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
    Box(modifier = modifier.width(width)) {
        CatalogTile(
            book = book,
            inLibrary = inLibrary,
            plain = true,
            compactCover = true,
            selected = selected,
            selectionMode = selectionMode,
            membership = membership,
            translatedTitle = translatedTitle,
            onClick = onClick,
            onLongClick = onLongClick,
        )
    }
}
