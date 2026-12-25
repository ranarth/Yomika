package ranarth.yomika.app.features.settings.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ranarth.yomika.app.R
import ranarth.yomika.app.di.ReaderGraph
import ranarth.yomika.feature.reader.ReaderStyle
import ranarth.yomika.feature.reader.ui.MangaReadingControls
import ranarth.yomika.feature.reader.ui.ReaderReadingControls
import ranarth.yomika.feature.reader.ui.ReaderStyleControls
import ranarth.yomika.uikit.ChipOption
import ranarth.yomika.uikit.ChipRow
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruRadius
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.SettingsPage
import ranarth.yomika.uikit.miruCardBorder
import ranarth.yomika.uikit.miruCardElevation
import ranarth.yomika.uikit.miruCardSurface

private enum class ReaderTab { Typography, Layout, Colors, Reading }

// Reader (Stitch): live preview card, tab chips, then only that tab's
// sections. Changes go straight to the same config the reader renders; the
// reader's Style sheet keeps every section in one scroll.
@Composable
fun ReaderSettingsScreen(
    contentPadding: PaddingValues,
    readerGraph: ReaderGraph,
) {
    val config by readerGraph.config.config.collectAsState()
    val style = config.style
    var tabName by rememberSaveable { mutableStateOf(ReaderTab.Typography.name) }
    val tab = ReaderTab.entries.firstOrNull { it.name == tabName } ?: ReaderTab.Typography
    val extra = LocalMiruExtraColors.current

    SettingsPage(contentPadding) {
        item(key = "reader-preview") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(MiruRadius.Xl),
                color = miruCardSurface(),
                shadowElevation = miruCardElevation(),
                border = miruCardBorder(),
                tonalElevation = 0.dp,
            ) {
                Column(Modifier.padding(MiruSpace.L)) {
                    Text(
                        text = stringResource(R.string.rd_live_preview),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${style.fontFamily} · ${style.fontSizeSp} sp · " +
                            "${"%.2f".format(style.lineHeight)}×",
                        style = MaterialTheme.typography.bodySmall,
                        color = extra.muted,
                    )
                    Spacer(Modifier.height(MiruSpace.M))
                    Text(
                        text = "The rain had stopped by the time she reached the " +
                            "old library, and the smell of wet paper rose to " +
                            "meet her at the door.",
                        fontFamily = when (style.fontFamily) {
                            "sans-serif" -> FontFamily.SansSerif
                            "monospace" -> FontFamily.Monospace
                            else -> FontFamily.Serif
                        },
                        fontSize = style.fontSizeSp.sp,
                        lineHeight = (style.fontSizeSp * style.lineHeight).sp,
                        letterSpacing = style.letterSpacingEm.sp,
                        fontWeight = if (style.bold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (style.italic) FontStyle.Italic else FontStyle.Normal,
                        textDecoration = if (style.underline) {
                            TextDecoration.Underline
                        } else {
                            TextDecoration.None
                        },
                        color = style.textColor?.let { Color(it) }
                            ?: MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
        item(key = "reader-tabs") {
            ChipRow(
                options = listOf(
                    ChipOption(ReaderTab.Typography.name, stringResource(R.string.rd_typography)),
                    ChipOption(ReaderTab.Layout.name, stringResource(R.string.rd_layout)),
                    ChipOption(ReaderTab.Colors.name, stringResource(R.string.rd_colors)),
                    ChipOption(ReaderTab.Reading.name, stringResource(R.string.rd_reading)),
                ),
                selectedIds = setOf(tab.name),
                onToggle = { tabName = it },
                pill = true,
                contentPadding = PaddingValues(0.dp),
            )
        }
        when (tab) {
            ReaderTab.Typography -> item(key = "reader-typography") {
                ReaderStyleControls(
                    style = style,
                    onStyleChange = readerGraph.config::setStyle,
                    onReset = { readerGraph.config.setStyle(ReaderStyle.Default) },
                    assets = readerGraph.assets,
                    visibleSections = setOf("typography"),
                )
            }
            ReaderTab.Layout -> item(key = "reader-layout") {
                ReaderStyleControls(
                    style = style,
                    onStyleChange = readerGraph.config::setStyle,
                    onReset = { readerGraph.config.setStyle(ReaderStyle.Default) },
                    assets = readerGraph.assets,
                    visibleSections = setOf("layout"),
                )
            }
            ReaderTab.Colors -> item(key = "reader-colors") {
                ReaderStyleControls(
                    style = style,
                    onStyleChange = readerGraph.config::setStyle,
                    onReset = { readerGraph.config.setStyle(ReaderStyle.Default) },
                    assets = readerGraph.assets,
                    visibleSections = setOf("colors", "reset"),
                )
            }
            ReaderTab.Reading -> {
                item(key = "reader-reading") {
                    ReaderReadingControls(
                        style = style,
                        onStyleChange = readerGraph.config::setStyle,
                    )
                }
                item(key = "reader-manga") {
                    MangaReadingControls(
                        mangaStyle = config.mangaStyle,
                        onMangaStyleChange = readerGraph.config::setMangaStyle,
                    )
                }
            }
        }
    }
}
