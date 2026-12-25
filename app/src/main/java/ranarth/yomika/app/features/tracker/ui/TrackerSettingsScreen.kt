package ranarth.yomika.app.features.tracker.ui

import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ranarth.yomika.app.R
import ranarth.yomika.app.features.settings.ui.SettingsSectionCard
import ranarth.yomika.app.features.tracker.data.MalApi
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

// Stitch "Tracker Settings (All Trackers)": sync toggles first, then the
// service list. MyAnimeList is the wired service; the rest render as in
// the mockup but stay disabled until implemented.
private data class TrackerService(val badge: String, val name: String, val color: Color)

private val otherServices = listOf(
    TrackerService("AL", "AniList", Color(0xFF02A9FF)),
    TrackerService("KT", "Kitsu", Color(0xFFF75239)),
    TrackerService("MU", "MangaUpdates", Color(0xFFF5A623)),
    TrackerService("SH", "Shikimori", Color(0xFF4C4C4C)),
    TrackerService("BG", "Bangumi", Color(0xFFF09199)),
)

@Composable
fun TrackerSettingsScreen(contentPadding: PaddingValues) {
    val state by TrackerStore.state.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val extra = LocalMiruExtraColors.current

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
                description = if (state.connected) {
                    stringResource(R.string.trk_connected_count, 1, otherServices.size + 1)
                } else {
                    stringResource(R.string.trk_available, otherServices.size + 1)
                },
            ) {
                // MyAnimeList row (Stitch): badge, name, account, refresh,
                // connected check; connect/disconnect below.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ServiceBadge("MAL", Color(0xFF2E51A2))
                    Column(Modifier.weight(1f)) {
                        Text(
                            "MyAnimeList",
                            style = MaterialTheme.typography.bodyMedium
                                .copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            if (state.connected) {
                                state.username.ifBlank {
                                    stringResource(R.string.trk_connected)
                                }
                            } else {
                                stringResource(R.string.trk_not_connected)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = extra.muted,
                        )
                    }
                    if (state.connected) {
                        IconButton(
                            onClick = {
                                refreshing = true
                                error = ""
                                scope.launch {
                                    runCatching { MalApi.refreshUsername() }
                                        .onFailure { error = it.message.orEmpty() }
                                    refreshing = false
                                }
                            },
                            enabled = !refreshing,
                        ) {
                            if (refreshing) {
                                CircularProgressIndicator(Modifier.size(20.dp))
                            } else {
                                Icon(
                                    Icons.Filled.Refresh,
                                    contentDescription = stringResource(R.string.trk_connected),
                                    tint = extra.muted,
                                )
                            }
                        }
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = stringResource(R.string.trk_connected),
                            tint = Color(0xFF4CAF50),
                        )
                    }
                }
                Spacer(Modifier.height(MiruSpace.M))
                if (state.connected) {
                    Text(
                        stringResource(R.string.trk_account, state.username),
                        style = MaterialTheme.typography.bodySmall,
                        color = extra.muted,
                    )
                    Spacer(Modifier.height(MiruSpace.S))
                    MiruButton(
                        onClick = { TrackerStore.disconnect() },
                        style = MiruButtonStyle.Secondary,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.trk_disconnect)) }
                } else {
                    MiruButton(
                        onClick = {
                            val url = TrackerStore.beginLogin()
                            if (url == null) {
                                error = context.getString(R.string.trk_client_missing)
                            } else {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(url)),
                                )
                            }
                        },
                        style = MiruButtonStyle.Primary,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.trk_login_mal)) }
                    if (!TrackerStore.clientIdConfigured) {
                        Spacer(Modifier.height(MiruSpace.S))
                        Text(
                            stringResource(R.string.trk_client_missing),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
                val shownError = error.ifBlank { state.lastError }
                if (shownError.isNotBlank()) {
                    Spacer(Modifier.height(MiruSpace.S))
                    Text(
                        stringResource(R.string.trk_login_failed, shownError),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                otherServices.forEach { service ->
                    Spacer(Modifier.height(MiruSpace.M))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        ServiceBadge(service.badge, service.color)
                        Column(Modifier.weight(1f)) {
                            Text(
                                service.name,
                                style = MaterialTheme.typography.bodyMedium
                                    .copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                stringResource(R.string.trk_not_connected),
                                style = MaterialTheme.typography.bodySmall,
                                color = extra.muted,
                            )
                        }
                        MiruButton(
                            onClick = {},
                            style = MiruButtonStyle.Secondary,
                            enabled = false,
                        ) { Text(stringResource(R.string.trk_connect)) }
                    }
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
}

@Composable
internal fun ServiceBadge(label: String, color: Color) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(MiruRadius.BadgeLarge))
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge
                .copy(fontWeight = FontWeight.Bold),
            color = Color.White,
        )
    }
}
