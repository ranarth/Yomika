package ranarth.yomika.app.features.reader.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import ranarth.yomika.app.R
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.app.features.settings.data.NovelTranslation
import ranarth.yomika.app.features.settings.ui.TranslationConfigContent
import ranarth.yomika.app.features.settings.ui.isTranslationSaveEnabled
import ranarth.yomika.app.features.translation.data.pluginIdOf
import ranarth.yomika.uikit.AppBottomSheet
import ranarth.yomika.uikit.ChipOption
import ranarth.yomika.uikit.ChipRow
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruRowDivider
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.SheetSection

/**
 * App-owned translation sheet content: the reader feature exposes the panel as
 * a slot, so per-book settings stay next to the settings screens that own them.
 */
@Composable
fun AppReaderTranslationPanel(
    bookUrl: String,
    onDismiss: () -> Unit,
) {
    val s = AppSettings
    var config by remember(bookUrl) {
        mutableStateOf(s.novelTranslation[bookUrl] ?: s.novelTranslation[ranarth.yomika.data.library.bookKeyUrl(bookUrl)] ?: NovelTranslation())
    }
    val plugin = s.pluginTranslation[ranarth.yomika.app.features.translation.data.translationSourceId(bookUrl)]
    val level = when {
        config.enabled -> R.string.rd_level_novel
        plugin?.enabled == true -> R.string.rd_level_plugin
        s.translationGlobalMode -> R.string.rd_level_global
        else -> R.string.rd_level_none
    }

    AppBottomSheet(
        title = stringResource(R.string.rd_translation),
        description = stringResource(R.string.rd_translation_desc),
        onClose = onDismiss,
        doneLabel = stringResource(R.string.st_save),
        doneEnabled = isTranslationSaveEnabled(config),
        onDone = {
            s.novelTranslation[bookUrl] = config
            onDismiss()
        },
    ) {
        // Section-style status line: same small muted label as every section
        // header, so the sheet reads as one rhythm before the editor starts.
        Text(
            text = stringResource(
                R.string.rd_translation_level_fmt,
                stringResource(level),
            ),
            style = MaterialTheme.typography.labelSmall,
            color = LocalMiruExtraColors.current.muted,
            modifier = Modifier.padding(vertical = MiruSpace.S),
        )
        MiruRowDivider()
        TranslationConfigContent(
            config = config,
            showScope = false,
            afterPair = { ParallelTranslationSection() },
        ) { config = it }
    }
}

// The reader keeps the global display mode here, next to the book's own
// translation settings. It applies immediately; Save stores only the book.
@Composable
private fun ParallelTranslationSection() {
    val s = AppSettings
    SheetSection(title = stringResource(R.string.st_tr_parallel_title)) {
        Text(
            text = stringResource(R.string.st_tr_parallel_desc),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // One scrolling chip line: the standard for every chip group, never a
        // wrapping FlowRow that steals vertical space.
        ChipRow(
            options = listOf(
                ChipOption("off", stringResource(R.string.st_off)),
                ChipOption("translation", stringResource(R.string.st_tr_order_translation)),
                ChipOption("original", stringResource(R.string.st_tr_order_original)),
            ),
            selectedIds = setOf(
                when {
                    !s.parallelEnabled -> "off"
                    s.parallelOrder == "TRANSLATION_FIRST" -> "translation"
                    else -> "original"
                },
            ),
            onToggle = { id ->
                when (id) {
                    "off" -> s.parallelEnabled = false
                    "translation" -> {
                        s.parallelEnabled = true
                        s.parallelOrder = "TRANSLATION_FIRST"
                    }
                    else -> {
                        s.parallelEnabled = true
                        s.parallelOrder = "ORIGINAL_FIRST"
                    }
                }
            },
            contentPadding = PaddingValues(0.dp),
            modifier = Modifier.padding(top = MiruSpace.S),
        )
        Text(
            text = stringResource(R.string.st_tr_parallel_hint),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = MiruSpace.Xs),
        )
    }
}
