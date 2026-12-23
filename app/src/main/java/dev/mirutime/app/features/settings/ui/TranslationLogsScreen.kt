package dev.mirutime.app.features.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import dev.mirutime.app.R
import dev.mirutime.app.features.translation.data.TranslationLogEntry
import dev.mirutime.app.features.translation.data.TranslationLogStore
import dev.mirutime.translator.TranslationLogOutcome
import dev.mirutime.uikit.AppBottomSheet
import dev.mirutime.uikit.ChipOption
import dev.mirutime.uikit.ChipRow
import dev.mirutime.uikit.LocalMiruExtraColors
import dev.mirutime.uikit.MiruRowDivider
import dev.mirutime.uikit.MiruSectionCard
import dev.mirutime.uikit.MiruSpace
import dev.mirutime.uikit.SettingsInfoRow
import dev.mirutime.uikit.SettingsPage
import dev.mirutime.uikit.SettingsValueRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// MiruProxy status colors, shared with its Activity Logs.
private val LogSuccess = Color(0xFF4EA87E)
private val LogFailed = Color(0xFFE05260)
private val LogTimeout = Color(0xFFE09158)
private val LogCache = Color(0xFF5B8DEF)
private val LogRunning = Color(0xFF9B6DD6)
private val LogCancelled = Color(0xFF8A8A93)

private fun outcomeColor(outcome: String): Color = when (outcome) {
    TranslationLogOutcome.SUCCESS.name -> LogSuccess
    TranslationLogOutcome.FAILED.name -> LogFailed
    TranslationLogOutcome.TIMEOUT.name -> LogTimeout
    TranslationLogOutcome.CACHE.name -> LogCache
    TranslationLogOutcome.CANCELLED.name -> LogCancelled
    else -> LogRunning
}

@Composable
private fun outcomeLabel(outcome: String): String = stringResource(
    when (outcome) {
        TranslationLogOutcome.SUCCESS.name -> R.string.st_tr_log_success
        TranslationLogOutcome.FAILED.name -> R.string.st_tr_log_failed
        TranslationLogOutcome.TIMEOUT.name -> R.string.st_tr_log_timeout
        TranslationLogOutcome.CACHE.name -> R.string.st_tr_log_cache
        TranslationLogOutcome.CANCELLED.name -> R.string.st_tr_log_cancelled
        else -> R.string.st_tr_log_running
    },
)

private fun formatDuration(durationMs: Long?): String {
    val ms = durationMs ?: return "—"
    return if (ms < 1_000) "$ms ms" else String.format(Locale.US, "%.1f s", ms / 1_000.0)
}

private fun formatTime(timestampMs: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))

/**
 * Translation logs: every provider request with the model and masked API
 * key that actually ran, newest first. Tap an entry for attempts and the
 * error detail.
 */
@Composable
fun TranslationLogsScreen(contentPadding: PaddingValues) {
    val liveEntries by TranslationLogStore.entries.collectAsState()
    var pausedSnapshot by remember { mutableStateOf<List<TranslationLogEntry>?>(null) }
    val entries = pausedSnapshot ?: liveEntries
    var filter by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<TranslationLogEntry?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val extra = LocalMiruExtraColors.current

    val filtered = if (filter == null) {
        entries
    } else {
        entries.filter { it.outcome == filter }
    }

    SettingsPage(contentPadding) {
        item(key = "logs") {
            MiruSectionCard(
                title = stringResource(R.string.st_tr_logs),
                description = stringResource(
                    R.string.st_tr_logs_count_fmt,
                    entries.size,
                ),
                actionLabel = if (entries.isEmpty()) {
                    null
                } else {
                    stringResource(R.string.st_tr_logs_clear)
                },
                onAction = { confirmClear = true },
                contentPadding = PaddingValues(0.dp),
            ) {
                SettingsValueRow(
                    title = stringResource(R.string.st_tr_logs),
                    value = stringResource(
                        if (pausedSnapshot == null) {
                            R.string.st_tr_logs_pause
                        } else {
                            R.string.st_tr_logs_resume
                        },
                    ),
                    onClick = {
                        pausedSnapshot = if (pausedSnapshot == null) {
                            liveEntries
                        } else {
                            null
                        }
                    },
                )
                MiruRowDivider()
                ChipRow(
                    options = listOf(
                        ChipOption("all", stringResource(R.string.st_tr_logs_filter_all)),
                        ChipOption(
                            TranslationLogOutcome.SUCCESS.name,
                            stringResource(R.string.st_tr_log_success),
                        ),
                        ChipOption(
                            TranslationLogOutcome.FAILED.name,
                            stringResource(R.string.st_tr_log_failed),
                        ),
                        ChipOption(
                            TranslationLogOutcome.TIMEOUT.name,
                            stringResource(R.string.st_tr_log_timeout),
                        ),
                        ChipOption(
                            TranslationLogOutcome.CACHE.name,
                            stringResource(R.string.st_tr_log_cache),
                        ),
                    ),
                    selectedIds = setOf(filter ?: "all"),
                    onToggle = { id -> filter = if (id == "all") null else id },
                    contentPadding = PaddingValues(MiruSpace.L),
                )
                if (filtered.isEmpty()) {
                    Text(
                        text = stringResource(R.string.st_tr_logs_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = extra.muted,
                        modifier = Modifier.padding(
                            horizontal = MiruSpace.L,
                            vertical = MiruSpace.M,
                        ),
                    )
                }
                filtered.forEachIndexed { index, entry ->
                    if (index > 0) MiruRowDivider()
                    TranslationLogRow(entry = entry, onClick = { selected = entry })
                }
            }
        }
    }

    selected?.let { entry ->
        // Re-read the live entry so a running request updates in the sheet.
        val live = entries.firstOrNull { it.id == entry.id } ?: entry
        TranslationLogDetailSheet(entry = live, onClose = { selected = null })
    }

    if (confirmClear) {
        AppBottomSheet(
            title = stringResource(R.string.st_tr_logs_clear),
            description = stringResource(R.string.st_tr_logs_clear_desc),
            onClose = { confirmClear = false },
            doneLabel = stringResource(R.string.st_delete),
            onDone = {
                TranslationLogStore.clear()
                confirmClear = false
            },
            doneDanger = true,
        ) {
            Spacer(modifier = Modifier.height(MiruSpace.Xs))
        }
    }
}

@Composable
private fun TranslationLogRow(entry: TranslationLogEntry, onClick: () -> Unit) {
    val extra = LocalMiruExtraColors.current
    val color = outcomeColor(entry.outcome)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = MiruSpace.L, vertical = MiruSpace.S),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = listOfNotNull(
                    providerLabel(entry.provider),
                    entry.model?.takeIf { it.isNotBlank() },
                ).joinToString(" · "),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = listOfNotNull(
                    formatTime(entry.timestampMs),
                    entry.keyLabel,
                    entry.host,
                    if (entry.units > 0) {
                        stringResource(
                            R.string.st_tr_log_detail_units_fmt,
                            entry.units,
                            entry.chars,
                        )
                    } else {
                        null
                    },
                ).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = extra.muted,
            )
            entry.error?.takeIf { it.isNotBlank() }?.let { error ->
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = LogFailed,
                    maxLines = 2,
                )
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(color.copy(alpha = 0.16f))
                    .padding(horizontal = MiruSpace.S, vertical = 2.dp),
            ) {
                Text(
                    text = outcomeLabel(entry.outcome),
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                )
            }
            Text(
                text = formatDuration(entry.durationMs),
                style = MaterialTheme.typography.bodySmall,
                color = extra.muted,
            )
        }
    }
}

@Composable
private fun TranslationLogDetailSheet(
    entry: TranslationLogEntry,
    onClose: () -> Unit,
) {
    val extra = LocalMiruExtraColors.current
    AppBottomSheet(
        title = outcomeLabel(entry.outcome),
        description = formatTime(entry.timestampMs),
        onClose = onClose,
    ) {
        SettingsInfoRow(
            title = stringResource(R.string.st_tr_log_detail_provider),
            value = providerLabel(entry.provider),
        )
        entry.model?.takeIf { it.isNotBlank() }?.let { model ->
            SettingsInfoRow(
                title = stringResource(R.string.st_tr_log_detail_model),
                value = model,
            )
        }
        entry.keyLabel?.let { key ->
            SettingsInfoRow(
                title = stringResource(R.string.st_tr_log_detail_key),
                value = key,
            )
        }
        entry.host?.let { host ->
            SettingsInfoRow(
                title = stringResource(R.string.st_tr_log_detail_host),
                value = host,
            )
        }
        SettingsInfoRow(
            title = stringResource(R.string.st_tr_log_detail_status),
            value = outcomeLabel(entry.outcome),
            valueColor = outcomeColor(entry.outcome),
        )
        entry.httpStatus?.let { status ->
            SettingsInfoRow(
                title = stringResource(R.string.st_tr_log_detail_http),
                value = status.toString(),
            )
        }
        SettingsInfoRow(
            title = stringResource(R.string.st_tr_log_detail_duration),
            value = formatDuration(entry.durationMs),
        )
        if (entry.units > 0) {
            SettingsInfoRow(
                title = stringResource(R.string.st_tr_logs),
                value = stringResource(
                    R.string.st_tr_log_detail_units_fmt,
                    entry.units,
                    entry.chars,
                ),
            )
        }
        entry.attempts.forEach { attempt ->
            MiruRowDivider()
            Column(modifier = Modifier.padding(vertical = MiruSpace.S)) {
                Text(
                    text = stringResource(
                        R.string.st_tr_log_detail_attempt_fmt,
                        attempt.attempt,
                    ) + " · " + outcomeLabel(attempt.outcome) +
                        " · " + formatDuration(attempt.durationMs),
                    style = MaterialTheme.typography.titleSmall,
                    color = outcomeColor(attempt.outcome),
                )
                val meta = listOfNotNull(
                    attempt.keyLabel,
                    attempt.httpStatus?.let { "HTTP $it" },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = extra.muted,
                    )
                }
                attempt.error?.takeIf { it.isNotBlank() }?.let { error ->
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall
                            .copy(fontFamily = FontFamily.Monospace),
                        color = extra.muted,
                    )
                }
            }
        }
        entry.error?.takeIf { it.isNotBlank() }?.let { error ->
            MiruRowDivider()
            Text(
                text = stringResource(R.string.st_tr_log_detail_error),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(top = MiruSpace.S),
            )
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall
                    .copy(fontFamily = FontFamily.Monospace),
                color = extra.muted,
            )
        }
    }
}
