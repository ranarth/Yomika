package dev.mirutime.app.features.settings.ui

import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.mirutime.app.R
import dev.mirutime.uikit.LocalMiruLocale
import dev.mirutime.uikit.MiruActionRow
import dev.mirutime.uikit.MiruRowDivider
import dev.mirutime.uikit.LocalMiruExtraColors
import dev.mirutime.uikit.MiruRadius
import dev.mirutime.uikit.MiruSpace
import dev.mirutime.uikit.miruCardBorder
import dev.mirutime.uikit.miruCardElevation
import dev.mirutime.uikit.miruCardSurface
import dev.mirutime.uikit.SettingsPage
import dev.mirutime.feature.reader.ReaderStyle
import dev.mirutime.app.features.settings.data.AppSettings
import dev.mirutime.app.features.settings.data.StorageBucket

// Settings home: NOT a wall of switches. Every
// section is its own screen; this page lists them in three groups, each row
// showing a live one-line summary of what is set inside. Nothing is edited
// here.
@Composable
fun SettingsScreen(
    contentPadding: PaddingValues,
    onOpen: (route: String) -> Unit,
    readerStyle: ReaderStyle = ReaderStyle.Default,
) {
    val settings = AppSettings
    val perNovel = !settings.translationGlobalMode
    val locale = LocalMiruLocale.current
    val context = LocalContext.current
    val storage = remember(context) {
        (context.applicationContext as dev.mirutime.app.MiruApp).storageUsageService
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
                MiruActionRow(
                    icon = Icons.Filled.Palette,
                    title = stringResource(R.string.st_appearance),
                    subtitle = appLanguageLabel(settings.appLanguage) + " · " +
                        stringResource(R.string.st_appearance_summary),
                    onClick = { onOpen(SettingsRoutes.Appearance) },
                )
                MiruRowDivider()
                MiruActionRow(
                    icon = Icons.Filled.LibraryBooks,
                    title = stringResource(R.string.st_library),
                    subtitle = stringResource(R.string.st_library_summary_fmt, settings.gridColumns) +
                        " · " + stringResource(
                        if (settings.listLayout == "grid") R.string.st_layout_grid else R.string.st_layout_list,
                    ),
                    onClick = { onOpen(SettingsRoutes.Library) },
                )
                MiruRowDivider()
                MiruActionRow(
                    icon = Icons.Filled.SystemUpdate,
                    title = stringResource(R.string.st_updates),
                    subtitle = if (settings.libraryAutoUpdate) {
                        stringResource(R.string.st_updates_summary_fmt, intervalLabel(settings.libraryIntervalHours))
                    } else {
                        stringResource(R.string.st_updates_summary_off)
                    },
                    onClick = { onOpen(SettingsRoutes.Updates) },
                )
                MiruRowDivider()
                MiruActionRow(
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
                MiruActionRow(
                    icon = Icons.Filled.MenuBook,
                    title = stringResource(R.string.st_reader),
                    subtitle = stringResource(
                        R.string.st_reader_summary_fmt,
                        readerStyle.fontSizeSp,
                        (readerStyle.lineHeight * 100).toInt(),
                    ),
                    onClick = { onOpen(SettingsRoutes.Reader) },
                )
                MiruRowDivider()
                MiruActionRow(
                    icon = Icons.Filled.Translate,
                    title = stringResource(R.string.st_translation),
                    subtitle = providerLabel(settings.provider) + " · " + stringResource(
                        if (perNovel) R.string.st_mode_per_novel else R.string.st_mode_global,
                    ),
                    onClick = { onOpen(SettingsRoutes.Translation) },
                )
                MiruRowDivider()
                MiruActionRow(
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
                MiruActionRow(
                    icon = Icons.Filled.Public,
                    title = stringResource(R.string.st_network),
                    subtitle = stringResource(
                        if (settings.cloudflareBypass) R.string.st_network_summary_on else R.string.st_network_summary_off,
                    ),
                    onClick = { onOpen(SettingsRoutes.Network) },
                )
                MiruRowDivider()
                MiruActionRow(
                    icon = Icons.Filled.Storage,
                    title = stringResource(R.string.st_data),
                    subtitle = stringResource(R.string.st_data_summary_fmt, storageSummary),
                    onClick = { onOpen(SettingsRoutes.Data) },
                )
                MiruRowDivider()
                MiruActionRow(
                    icon = Icons.Filled.Backup,
                    title = stringResource(R.string.st_backup),
                    subtitle = stringResource(
                        if (settings.autoBackup) R.string.st_backup_summary_on else R.string.st_backup_summary_off,
                    ),
                    onClick = { onOpen(SettingsRoutes.Backup) },
                )
                MiruRowDivider()
                MiruActionRow(
                    icon = Icons.Filled.Info,
                    title = stringResource(R.string.st_about),
                    subtitle = stringResource(R.string.st_about_summary),
                    onClick = { onOpen(SettingsRoutes.About) },
                )
            }
        }
    }
    // Stitch layout: FAB shortcut straight to the translation logs.
    FloatingActionButton(
        onClick = { onOpen(SettingsRoutes.TranslationLogs) },
        shape = RoundedCornerShape(MiruRadius.Large),
        containerColor = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier
            .align(Alignment.BottomEnd)
            .padding(
                end = MiruSpace.L,
                bottom = contentPadding.calculateBottomPadding() + MiruSpace.L,
            )
            .size(56.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Terminal,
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
            shape = RoundedCornerShape(MiruRadius.Card),
            color = miruCardSurface(),
            shadowElevation = miruCardElevation(),
            border = miruCardBorder(),
            tonalElevation = 0.dp,
        ) {
            Column(Modifier.fillMaxWidth()) { content() }
        }
    }
}
