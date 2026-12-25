package ranarth.yomika.app.features.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import ranarth.yomika.app.R
import ranarth.yomika.uikit.LocalMiruLocale
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruRadius
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.miruCardBorder
import ranarth.yomika.uikit.miruCardElevation
import ranarth.yomika.uikit.miruCardSurface
import ranarth.yomika.uikit.SettingsPage
import ranarth.yomika.feature.reader.ReaderStyle
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.app.features.settings.data.StorageBucket
import ranarth.yomika.app.features.tracker.data.TrackerStore

// Settings home: NOT a wall of switches. Every
// section is its own screen; this page lists them in three groups, each row
// showing a live one-line summary of what is set inside. Nothing is edited
// here.
@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    onOpen: (route: String) -> Unit,
    readerStyle: ReaderStyle = ReaderStyle.Default,
    appUpdateAvailable: Boolean = false,
    onAppUpdateClick: () -> Unit = {},
) {
    val settings = AppSettings
    val trackerState by TrackerStore.state.collectAsState()
    val perNovel = !settings.translationGlobalMode
    val locale = LocalMiruLocale.current
    val context = LocalContext.current
    val storage = remember(context) {
        (context.applicationContext as ranarth.yomika.app.YomikaApp).storageUsageService
    }
    var storageTotal by remember { mutableStateOf(0L) }
    // "…" until storage.refresh() returns: a 0 B summary would be a lie.
    var storageLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(storage) {
        storageTotal = runCatching { storage.refresh().totalBytes }.getOrDefault(0L)
        storageLoaded = true
    }
    val storageSummary = if (storageLoaded) {
        formatBytes(storageTotal, locale)
    } else {
        stringResource(R.string.loading_value)
    }

    Box(Modifier.fillMaxSize()) {
    SettingsPage(contentPadding, bottomInset = 72.dp) {
        item(key = "app") {
            SettingsGroup(
                title = stringResource(R.string.st_group_app),
                description = stringResource(R.string.st_group_app_desc),
            ) {
                SettingsMenuRow(
                    icon = Icons.Filled.Palette,
                    title = stringResource(R.string.st_appearance),
                    subtitle = appLanguageLabel(settings.appLanguage) + " · " +
                        stringResource(R.string.st_appearance_summary),
                    onClick = { onOpen(SettingsRoutes.Appearance) },
                )
                SettingsMenuDivider()
                SettingsMenuRow(
                    icon = Icons.Filled.LibraryBooks,
                    title = stringResource(R.string.st_library),
                    subtitle = stringResource(R.string.st_library_summary_fmt, settings.gridColumns) +
                        " · " + stringResource(
                        if (settings.listLayout == "grid") R.string.st_layout_grid else R.string.st_layout_list,
                    ),
                    onClick = { onOpen(SettingsRoutes.Library) },
                )
                SettingsMenuDivider()
                SettingsMenuRow(
                    icon = Icons.Filled.SystemUpdate,
                    title = stringResource(R.string.st_updates),
                    subtitle = if (settings.libraryAutoUpdate) {
                        stringResource(R.string.st_updates_summary_fmt, intervalLabel(settings.libraryIntervalHours))
                    } else {
                        stringResource(R.string.st_updates_summary_off)
                    },
                    onClick = { onOpen(SettingsRoutes.Updates) },
                )
                SettingsMenuDivider()
                SettingsMenuRow(
                    icon = Icons.Filled.Download,
                    title = stringResource(R.string.st_downloads),
                    subtitle = stringResource(R.string.st_downloads_summary),
                    onClick = { onOpen(SettingsRoutes.Downloads) },
                )
            }
        }
        item(key = "reading") {
            SettingsGroup(
                title = stringResource(R.string.st_group_reading),
                description = stringResource(R.string.st_group_reading_desc),
            ) {
                SettingsMenuRow(
                    icon = Icons.Filled.MenuBook,
                    title = stringResource(R.string.st_reader),
                    subtitle = stringResource(
                        R.string.st_reader_summary_fmt,
                        readerStyle.fontSizeSp,
                        (readerStyle.lineHeight * 100).toInt(),
                    ),
                    onClick = { onOpen(SettingsRoutes.Reader) },
                )
                SettingsMenuDivider()
                SettingsMenuRow(
                    icon = Icons.Filled.Sync,
                    title = stringResource(R.string.st_tracker),
                    subtitle = if (trackerState.connectedCount > 0) {
                        stringResource(
                            R.string.trk_connected_count,
                            trackerState.connectedCount,
                            9,
                        )
                    } else {
                        stringResource(R.string.trk_not_connected)
                    },
                    onClick = { onOpen(SettingsRoutes.Tracker) },
                )
                SettingsMenuDivider()
                SettingsMenuRow(
                    icon = Icons.Filled.Translate,
                    title = stringResource(R.string.st_translation),
                    subtitle = providerLabel(settings.provider) + " · " + stringResource(
                        if (perNovel) R.string.st_mode_per_novel else R.string.st_mode_global,
                    ),
                    onClick = { onOpen(SettingsRoutes.Translation) },
                )
                SettingsMenuDivider()
                SettingsMenuRow(
                    icon = Icons.Filled.FindReplace,
                    title = stringResource(R.string.st_regex),
                    subtitle = stringResource(
                        R.string.st_regex_summary_fmt,
                        settings.globalRegexRules.count { it.enabled },
                        settings.globalRegexRules.size,
                    ),
                    onClick = { onOpen(SettingsRoutes.Regex) },
                )
            }
        }
        item(key = "system") {
            SettingsGroup(
                title = stringResource(R.string.st_group_system),
                description = stringResource(R.string.st_group_system_desc),
            ) {
                SettingsMenuRow(
                    icon = Icons.Filled.Public,
                    title = stringResource(R.string.st_network),
                    subtitle = stringResource(
                        if (settings.cloudflareBypass) R.string.st_network_summary_on else R.string.st_network_summary_off,
                    ),
                    onClick = { onOpen(SettingsRoutes.Network) },
                )
                SettingsMenuDivider()
                SettingsMenuRow(
                    icon = Icons.Filled.Storage,
                    title = stringResource(R.string.st_data),
                    subtitle = stringResource(R.string.st_data_summary_fmt, storageSummary),
                    onClick = { onOpen(SettingsRoutes.Data) },
                )
                SettingsMenuDivider()
                SettingsMenuRow(
                    icon = Icons.Filled.Backup,
                    title = stringResource(R.string.st_backup),
                    subtitle = stringResource(
                        if (settings.autoBackup) R.string.st_backup_summary_on else R.string.st_backup_summary_off,
                    ),
                    onClick = { onOpen(SettingsRoutes.Backup) },
                )
                SettingsMenuDivider()
                SettingsMenuRow(
                    icon = Icons.Filled.Info,
                    title = stringResource(R.string.st_about),
                    subtitle = stringResource(R.string.st_about_summary),
                    onClick = { onOpen(SettingsRoutes.About) },
                    badge = if (appUpdateAvailable) {
                        stringResource(R.string.st_updates_modal_update)
                    } else {
                        null
                    },
                    onBadgeClick = onAppUpdateClick,
                )
            }
        }
    }
    // Stitch layout: FAB shortcut straight to the translation logs, only
    // when the user enabled it (Logs & Scope toggle, off by default).
    if (settings.translationLogsFabEnabled) FloatingActionButton(
        onClick = { onOpen(SettingsRoutes.TranslationLogs) },
        shape = RoundedCornerShape(MiruRadius.Xl),
        containerColor = LocalMiruExtraColors.current.accent,
        contentColor = LocalMiruExtraColors.current.onAccent,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(
                end = MiruSpace.L,
                bottom = contentPadding.calculateBottomPadding() + MiruSpace.L,
            )
            .size(56.dp),
    ) {
        Icon(
            imageVector = CodeSlashIcon,
            contentDescription = stringResource(R.string.st_tr_logs),
        )
    }
    }
}

// Stitch layout: the group title and description sit above the card, the
// card itself holds only the rows.
@Composable
private fun SettingsGroup(
    title: String,
    description: String,
    content: @Composable () -> Unit,
) {
    val extra = LocalMiruExtraColors.current
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = MiruSpace.Xs),
        )
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = extra.muted,
            modifier = Modifier.padding(horizontal = MiruSpace.Xs),
        )
        Spacer(Modifier.height(MiruSpace.S))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(MiruRadius.Xl),
            color = miruCardSurface(),
            shadowElevation = miruCardElevation(),
            border = miruCardBorder(),
            tonalElevation = 0.dp,
        ) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}

// Stitch menu row: 36dp icon badge (12dp radius, surface-container plate,
// primary icon), 14sp semibold title over a 12sp summary, forward arrow.
@Composable
private fun SettingsMenuRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    badge: String? = null,
    onBadgeClick: () -> Unit = {},
) {
    val extra = LocalMiruExtraColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = MiruSpace.L, vertical = MiruSpace.M),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(MiruRadius.BadgeLarge))
                .background(extra.accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = extra.accent,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium
                    .copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = extra.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (badge != null) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall
                    .copy(fontWeight = FontWeight.SemiBold),
                color = extra.onAccent,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(extra.accent)
                    .clickable(role = Role.Button, onClick = onBadgeClick)
                    .padding(horizontal = MiruSpace.S, vertical = MiruSpace.Xs),
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = extra.muted,
            modifier = Modifier.size(18.dp),
        )
    }
}

@Composable
private fun SettingsMenuDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(1.dp)
            .background(MaterialTheme.colorScheme.outlineVariant),
    )
}

// Stitch FAB glyph: </> drawn as a stroked vector (Material's Code icon has
// no slash).
private val CodeSlashIcon: ImageVector = ImageVector.Builder(
    name = "CodeSlash",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(8f, 7f)
        lineTo(3f, 12f)
        lineTo(8f, 17f)
    }
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(16f, 7f)
        lineTo(21f, 12f)
        lineTo(16f, 17f)
    }
    path(
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ) {
        moveTo(14f, 5f)
        lineTo(10f, 19f)
    }
}.build()
