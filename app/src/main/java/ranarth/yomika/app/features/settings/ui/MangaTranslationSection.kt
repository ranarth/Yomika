package ranarth.yomika.app.features.settings.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import ranarth.yomika.app.R
import ranarth.yomika.app.features.manga.MangaFeature
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.uikit.AppCenteredDialog
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruButton
import ranarth.yomika.uikit.MiruButtonStyle
import ranarth.yomika.uikit.MiruChipFlow
import ranarth.yomika.uikit.MiruFilterChip
import ranarth.yomika.uikit.MiruRowDivider
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.SettingsRadioRow
import ranarth.yomika.uikit.SettingsSliderRow
import ranarth.yomika.uikit.SettingsValueRow
import kotlinx.coroutines.launch

/**
 * Rows for the manga lettering controls. The host supplies the section wrapper
 * (`SheetSection` in every sheet, `MiruSectionCard` on the settings screen), so
 * this block folds and looks exactly like the sections beside it instead of
 * inventing its own header.
 *
 * Models are never fetched automatically: the row asks, then downloads on confirm.
 * Renders nothing in the plain build (no engine, no models).
 */
@Composable
fun MangaTranslationSection(
    showPerformance: Boolean = false,
    // Sheets hosting this section have no settings navigation; only the translation
    // settings screen passes a route to the OCR models page.
    onOpenOcrModels: () -> Unit = {},
) {
    val context = LocalContext.current
    if (!MangaFeature.available(context)) {
        // The plain APK has no engine on purpose: it must not claim the device is too weak.
        if (!MangaFeature.compiledIn()) return
        SettingsValueRow(
            title = stringResource(R.string.st_manga_title),
            subtitle = stringResource(R.string.st_manga_not_supported),
            value = "",
            onClick = {},
        )
        return
    }
    val am = context.getSystemService(android.app.ActivityManager::class.java)
    val memoryInfo = android.app.ActivityManager.MemoryInfo().also { am?.getMemoryInfo(it) }
    // Physical RAM, not the Java heap class: a 4 GB device reports memoryClass 192 and would be
    // treated as 2 GB here (clamping the lookahead to 4 and hiding the top of the range).
    val lowRam = ranarth.yomika.feature.reader.MangaReaderLimits.isLowRam(memoryInfo.totalMem)
    // "Several pages ahead" is the requirement; 0/1 made every turn wait for the engine.
    // One window for translation and page preload: at least two, two by default.
    val minAhead = ranarth.yomika.feature.reader.MangaReaderLimits.AheadMin
    val maxAhead = if (lowRam) {
        ranarth.yomika.feature.reader.MangaReaderLimits.LowRamAheadMax
    } else {
        ranarth.yomika.feature.reader.MangaReaderLimits.AheadMax
    }
    val s = AppSettings
    val scope = rememberCoroutineScope()
    var ui by remember { mutableStateOf(MangaFeature.UiState(false, 0L, MangaFeature.knownSources())) }
    var downloading by remember { mutableStateOf(false) }
    var percent by remember { mutableStateOf(0) }
    var downloadName by remember { mutableStateOf("") }
    var downloadError by remember { mutableStateOf(false) }
    var confirmDownload by remember { mutableStateOf(false) }
    var confirmDeleteEngine by remember { mutableStateOf(false) }
    var deletingEngine by remember { mutableStateOf(false) }
    suspend fun refresh() { ui = withContext(Dispatchers.IO) { MangaFeature.uiState(context) } }
    LaunchedEffect(Unit) { refresh() }

    if (showPerformance) {
        SettingsRadioRow(
            title = stringResource(R.string.st_manga_mode_page),
            subtitle = stringResource(R.string.st_manga_mode_page_desc),
            selected = s.mangaTranslationMode == "page",
            onClick = { s.mangaTranslationMode = "page" },
        )
        MiruRowDivider()
        SettingsRadioRow(
            title = stringResource(R.string.st_manga_mode_chapter),
            subtitle = stringResource(R.string.st_manga_mode_chapter_desc),
            selected = s.mangaTranslationMode == "chapter",
            onClick = { s.mangaTranslationMode = "chapter" },
        )
        MiruRowDivider()
        val ahead = s.mangaTranslationAhead.coerceIn(minAhead, maxAhead)
        SettingsSliderRow(
            title = stringResource(R.string.st_manga_ahead),
            valueText = ahead.toString(),
            value = ahead.toFloat(),
            range = minAhead.toFloat()..maxAhead.toFloat(),
            steps = (maxAhead - minAhead - 1).coerceAtLeast(0),
            onChange = { s.mangaTranslationAhead = it.toInt().coerceIn(minAhead, maxAhead) },
            subtitle = stringResource(R.string.st_manga_ahead_desc) + " " +
                stringResource(R.string.st_manga_ahead_safe),
        )
        MiruRowDivider()
    }
    // OCR languages as chips under the title: installed ones carry the accent fill and a
    // check, missing ones stay plain. The whole row (chips included) opens the OCR models
    // page where each language is downloaded or deleted on its own.
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onOpenOcrModels)
            .padding(horizontal = MiruSpace.L, vertical = MiruSpace.S),
    ) {
        Text(
            text = stringResource(R.string.st_manga_ocr_models),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = stringResource(R.string.st_manga_ocr_models_desc),
            style = MaterialTheme.typography.bodySmall,
            color = LocalMiruExtraColors.current.muted,
        )
        Spacer(Modifier.height(MiruSpace.S))
        MiruChipFlow {
            MangaFeature.knownSources().forEach { tag ->
                val installed = tag in ui.sources
                MiruFilterChip(
                    selected = installed,
                    onClick = onOpenOcrModels,
                    label = tag,
                    leadingIcon = if (installed) Icons.Filled.Check else null,
                )
            }
        }
    }
    MiruRowDivider()
    SettingsValueRow(
        title = stringResource(R.string.st_manga_models_title),
        subtitle = when {
            downloading -> downloadName
            downloadError -> stringResource(R.string.st_manga_models_failed)
            ui.modelsPresent -> null
            else -> stringResource(R.string.st_manga_models_missing)
        },
        value = when {
            downloading -> stringResource(R.string.st_manga_models_progress, percent)
            ui.modelsPresent -> stringResource(R.string.st_manga_models_ready)
            else -> stringResource(R.string.st_manga_models_download)
        },
        enabled = !downloading && !deletingEngine,
        // Present models can be tapped too: the download verifies every file against the
        // latest manifest and re-fetches anything outdated or damaged.
        onClick = { confirmDownload = true },
    )
    if (ui.anyModelsPresent) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MiruSpace.L, vertical = MiruSpace.S),
        ) {
            MiruButton(
                onClick = { confirmDeleteEngine = true },
                modifier = Modifier.fillMaxWidth(),
                // Error-tinted pill, not Secondary: in light glass the
                // near-white secondary fill left this looking washed out.
                style = MiruButtonStyle.DestructiveContainer,
                enabled = !downloading && !deletingEngine,
                busy = deletingEngine,
            ) {
                Text(text = stringResource(R.string.st_manga_models_delete))
            }
        }
    }

    if (confirmDownload) {
        AppCenteredDialog(
            title = stringResource(R.string.st_manga_models_title),
            description = stringResource(
                if (ui.modelsPresent) {
                    R.string.st_manga_models_verify_confirm
                } else {
                    R.string.st_manga_models_confirm
                },
            ),
            onClose = { confirmDownload = false },
            closeLabel = stringResource(R.string.st_cancel),
            doneLabel = stringResource(R.string.st_manga_models_download),
            onDone = {
                confirmDownload = false
                downloading = true
                downloadError = false
                percent = 0
                scope.launch {
                    MangaFeature.downloadModels(
                        context,
                        onProgress = { p, name -> percent = p; downloadName = name },
                        onDone = { ok ->
                            downloading = false
                            if (!ok) { percent = 0; downloadError = true }
                            scope.launch { refresh() }
                        },
                    )
                }
            },
        ) {
            // The description carries the size and the network requirement.
        }
    }

    if (confirmDeleteEngine) {
        AppCenteredDialog(
            title = stringResource(R.string.st_manga_models_delete),
            description = stringResource(R.string.st_manga_models_delete_confirm),
            onClose = { confirmDeleteEngine = false },
            closeLabel = stringResource(R.string.st_cancel),
            doneLabel = stringResource(R.string.st_delete),
            doneDanger = true,
            onDone = {
                confirmDeleteEngine = false
                deletingEngine = true
                downloadError = false
                MangaFeature.deleteEngineModels(context) {
                    deletingEngine = false
                    scope.launch { refresh() }
                }
            },
        ) {
            // The description carries what is deleted and what is kept.
        }
    }
}
