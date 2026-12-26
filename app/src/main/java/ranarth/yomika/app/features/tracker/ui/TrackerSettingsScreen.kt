package ranarth.yomika.app.features.tracker.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ranarth.yomika.app.R
import ranarth.yomika.app.features.settings.ui.SettingsSectionCard
import ranarth.yomika.app.features.tracker.data.TrackerClients
import ranarth.yomika.app.features.tracker.data.TrackerService
import ranarth.yomika.app.features.tracker.data.TrackerStore
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruButton
import ranarth.yomika.uikit.MiruButtonStyle
import ranarth.yomika.uikit.MiruRadius
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.SettingsPage
import ranarth.yomika.uikit.SettingsSwitchRow
import ranarth.yomika.uikit.SettingsValueRow
import kotlinx.coroutines.launch

// Stitch "Tracker Settings (All Trackers)": sync toggles first, then all
// nine Mihon services with connect/disconnect per service.
@Composable
fun TrackerSettingsScreen(contentPadding: PaddingValues) {
    val state by TrackerStore.state.collectAsState()
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf<TrackerService?>(null) }
    var connectService by remember { mutableStateOf<TrackerService?>(null) }
    var error by remember { mutableStateOf("") }
    val extra = LocalMiruExtraColors.current
    val services = TrackerService.entries

    SettingsPage(contentPadding) {
        item(key = "tracker-sync") {
            SettingsSectionCard(title = stringResource(R.string.st_tracker)) {
                SettingsSwitchRow(
                    title = stringResource(R.string.trk_update_after_reading),
                    subtitle = stringResource(R.string.trk_update_after_reading_desc),
                    checked = state.updateAfterReading,
                    onChange = TrackerStore::setUpdateAfterReading,
                    horizontalPadding = 0.dp,
                )
                SettingsValueRow(
                    title = stringResource(R.string.trk_update_marked_read),
                    value = stringResource(
                        if (state.updateWhenMarkedRead) R.string.trk_always
                        else R.string.trk_never,
                    ),
                    onClick = {
                        TrackerStore.setUpdateWhenMarkedRead(!state.updateWhenMarkedRead)
                    },
                    horizontalPadding = 0.dp,
                )
            }
        }
        item(key = "tracker-services") {
            SettingsSectionCard(
                title = stringResource(R.string.trk_trackers),
                description = if (state.connectedCount > 0) {
                    stringResource(
                        R.string.trk_connected_count,
                        state.connectedCount,
                        services.size,
                    )
                } else {
                    stringResource(R.string.trk_available, services.size)
                },
            ) {
                services.forEachIndexed { index, service ->
                    if (index > 0) Spacer(Modifier.height(MiruSpace.M))
                    val account = state.account(service)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        ServiceBadge(service)
                        Column(Modifier.weight(1f)) {
                            Text(
                                service.displayName,
                                style = MaterialTheme.typography.bodyMedium
                                    .copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                if (account.connected) {
                                    account.username.ifBlank {
                                        stringResource(R.string.trk_connected)
                                    }
                                } else {
                                    stringResource(R.string.trk_not_connected)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = extra.muted,
                            )
                        }
                        if (account.connected) {
                            IconButton(
                                onClick = {
                                    refreshing = service
                                    error = ""
                                    scope.launch {
                                        runCatching {
                                            TrackerClients.client(service)
                                                ?.refreshUsername()
                                                ?: error("unsupported")
                                        }.onFailure { error = it.message.orEmpty() }
                                        refreshing = null
                                    }
                                },
                                enabled = refreshing == null,
                            ) {
                                if (refreshing == service) {
                                    CircularProgressIndicator(Modifier.size(20.dp))
                                } else {
                                    Icon(
                                        Icons.Filled.Refresh,
                                        contentDescription = stringResource(
                                            R.string.trk_connected,
                                        ),
                                        tint = extra.muted,
                                    )
                                }
                            }
                            Icon(
                                Icons.Filled.Check,
                                contentDescription = stringResource(
                                    R.string.trk_connected,
                                ),
                                tint = Color(0xFF4CAF50),
                            )
                        }
                    }
                    Spacer(Modifier.height(MiruSpace.S))
                    if (account.connected) {
                        MiruButton(
                            onClick = { TrackerStore.disconnect(service) },
                            style = MiruButtonStyle.Secondary,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(stringResource(R.string.trk_disconnect)) }
                    } else {
                        MiruButton(
                            onClick = { connectService = service },
                            style = MiruButtonStyle.Primary,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                stringResource(
                                    R.string.trk_login_service,
                                    service.displayName,
                                ),
                            )
                        }
                    }
                }
                val shownError = error.ifBlank { state.lastError }
                if (shownError.isNotBlank()) {
                    Spacer(Modifier.height(MiruSpace.S))
                    Text(
                        shownError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        item(key = "tracker-info") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(MiruSpace.S),
                modifier = Modifier.padding(horizontal = MiruSpace.Xs),
            ) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = extra.muted,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    stringResource(R.string.trk_info),
                    style = MaterialTheme.typography.bodySmall,
                    color = extra.muted,
                )
            }
        }
    }

    connectService?.let { service ->
        TrackerConnectDialog(
            service = service,
            onDismiss = { connectService = null },
            onConnected = { connectService = null },
        )
    }
}

/**
 * Service identity badge: the service's real icon in a rounded square.
 * Vector brand glyphs (AniList, Kitsu, MangaUpdates, Shikimori; Simple
 * Icons, CC0) sit padded on the brand color; Bangumi, Hikka, MangaBaka
 * and Comick use their official site icons full-bleed. MyAnimeList keeps
 * its letter badge.
 */
@Composable
internal fun ServiceBadge(service: TrackerService, size: Int = 44) {
    val iconRes = when (service) {
        TrackerService.MangaBaka -> R.drawable.ic_tracker_mangabaka
        TrackerService.MyAnimeList -> null
        TrackerService.AniList -> R.drawable.ic_tracker_anilist
        TrackerService.Kitsu -> R.drawable.ic_tracker_kitsu
        TrackerService.MangaUpdates -> R.drawable.ic_tracker_mangaupdates
        TrackerService.Shikimori -> R.drawable.ic_tracker_shikimori
        TrackerService.Bangumi -> R.drawable.ic_tracker_bangumi
        TrackerService.Hikka -> R.drawable.ic_tracker_hikka
        TrackerService.Comick -> R.drawable.ic_tracker_comick
    }
    val fullBleed = service in setOf(
        TrackerService.MangaBaka,
        TrackerService.Bangumi,
        TrackerService.Hikka,
        TrackerService.Comick,
    )
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(RoundedCornerShape(MiruRadius.BadgeLarge))
            .background(Color(service.brandColor)),
        contentAlignment = Alignment.Center,
    ) {
        if (iconRes == null) {
            Text(
                service.badge,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.Bold,
                    fontSize = if (size < 44) 12.sp else 14.sp,
                ),
                color = Color.White,
            )
        } else {
            Image(
                painter = painterResource(iconRes),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = if (fullBleed) {
                    Modifier.size(size.dp)
                } else {
                    Modifier.size((size * 0.68f).dp)
                },
            )
        }
    }
}
