package ranarth.yomika.app.features.settings.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ranarth.yomika.app.R
import ranarth.yomika.app.features.manga.MangaFeature
import ranarth.yomika.uikit.AppBottomSheet
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruButton
import ranarth.yomika.uikit.MiruButtonStyle
import ranarth.yomika.uikit.MiruRowDivider
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.SettingsPage

/**
 * Per-language OCR models. Japanese and Chinese share one recognition model, so they are a
 * single unit; English and Korean download and delete on their own. Downloading one unit
 * never touches the other model files, and deleting one only removes its own files.
 */
@Composable
fun OcrModelsScreen(contentPadding: PaddingValues) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var units by remember { mutableStateOf<List<MangaFeature.OcrModelUnit>>(emptyList()) }
    var busyUnit by remember { mutableStateOf<String?>(null) }
    var percent by remember { mutableStateOf(0) }
    var failedUnit by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<MangaFeature.OcrModelUnit?>(null) }

    suspend fun refresh() {
        units = withContext(Dispatchers.IO) { MangaFeature.ocrModelUnits(context) }
    }
    LaunchedEffect(Unit) { refresh() }

    SettingsPage(contentPadding) {
        item(key = "ocr-models") {
            SettingsSectionCard(
                title = stringResource(R.string.st_manga_ocr_models),
                description = stringResource(R.string.st_manga_ocr_models_header_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                units.forEachIndexed { index, unit ->
                    if (index > 0) MiruRowDivider()
                    val title = stringResource(
                        when (unit.id) {
                            "en" -> R.string.st_manga_ocr_unit_en
                            "ko" -> R.string.st_manga_ocr_unit_ko
                            else -> R.string.st_manga_ocr_unit_ja_zh
                        },
                    )
                    val busy = busyUnit == unit.id
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = MiruSpace.L, vertical = MiruSpace.S),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(
                                    if (unit.installed) {
                                        R.string.st_manga_ocr_installed
                                    } else {
                                        R.string.st_manga_ocr_not_installed
                                    },
                                    formatBytes(unit.bytes, uiLocale()),
                                ) + " · " + unit.sources.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalMiruExtraColors.current.muted,
                            )
                            if (failedUnit == unit.id) {
                                Text(
                                    text = stringResource(R.string.st_manga_models_failed),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                        Spacer(Modifier.width(MiruSpace.M))
                        if (unit.installed) {
                            MiruButton(
                                onClick = { confirmDelete = unit },
                                style = MiruButtonStyle.Secondary,
                                enabled = busyUnit == null,
                                busy = busy,
                            ) {
                                Text(
                                    text = stringResource(R.string.st_delete),
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        } else {
                            MiruButton(
                                onClick = {
                                    busyUnit = unit.id
                                    failedUnit = null
                                    percent = 0
                                    MangaFeature.downloadOcrModel(
                                        context,
                                        unit.id,
                                        onProgress = { p, _ -> percent = p },
                                        onDone = { ok ->
                                            busyUnit = null
                                            if (!ok) failedUnit = unit.id
                                            scope.launch { refresh() }
                                        },
                                    )
                                },
                                style = MiruButtonStyle.Primary,
                                enabled = busyUnit == null,
                                busy = busy,
                            ) {
                                Text(
                                    text = if (busy) {
                                        stringResource(R.string.st_manga_models_progress, percent)
                                    } else {
                                        stringResource(R.string.st_manga_models_download)
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    confirmDelete?.let { unit ->
        val title = stringResource(
            when (unit.id) {
                "en" -> R.string.st_manga_ocr_unit_en
                "ko" -> R.string.st_manga_ocr_unit_ko
                else -> R.string.st_manga_ocr_unit_ja_zh
            },
        )
        AppBottomSheet(
            title = stringResource(R.string.st_delete),
            description = stringResource(R.string.st_manga_ocr_delete_confirm, title),
            onClose = { confirmDelete = null },
            closeLabel = stringResource(R.string.st_cancel),
            doneLabel = stringResource(R.string.st_delete),
            doneDanger = true,
            onDone = {
                confirmDelete = null
                busyUnit = unit.id
                failedUnit = null
                MangaFeature.deleteOcrModel(context, unit.id) { ok ->
                    busyUnit = null
                    if (!ok) failedUnit = unit.id
                    scope.launch { refresh() }
                }
            },
        ) {
            // The description names the language that stops being recognised.
        }
    }
}
