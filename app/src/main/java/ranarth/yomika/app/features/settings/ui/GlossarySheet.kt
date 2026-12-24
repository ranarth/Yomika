package ranarth.yomika.app.features.settings.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import ranarth.yomika.app.R
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.app.features.settings.data.GlossaryTerm
import ranarth.yomika.uikit.AppBottomSheet
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruButton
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
