package dev.mirutime.app.features.settings.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.mirutime.app.R
import dev.mirutime.app.features.translation.data.TranslationLogEntry
import dev.mirutime.app.features.translation.data.TranslationLogStore
import dev.mirutime.translator.TranslationLogOutcome
import dev.mirutime.uikit.AppBottomSheet
import dev.mirutime.uikit.LocalMiruExtraColors
import dev.mirutime.uikit.MiruRadius
import dev.mirutime.uikit.MiruRowDivider
import dev.mirutime.uikit.MiruSpace
import dev.mirutime.uikit.SettingsInfoRow
import dev.mirutime.uikit.SettingsPage
import dev.mirutime.uikit.miruCardBorder
import dev.mirutime.uikit.miruCardElevation
import dev.mirutime.uikit.miruCardSurface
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

private fun outcomeTag(outcome: String): String = when (outcome) {
    TranslationLogOutcome.SUCCESS.name -> "OK"
    TranslationLogOutcome.FAILED.name -> "ERR"
    TranslationLogOutcome.TIMEOUT.name -> "TIMEOUT"
    TranslationLogOutcome.CACHE.name -> "CACHE"
    TranslationLogOutcome.CANCELLED.name -> "CANCELLED"
    else -> "RUNNING"
}

private fun formatDuration(durationMs: Long?): String {
    val ms = durationMs ?: return "—"
    return if (ms < 1_000) "$ms ms" else String.format(Locale.US, "%.1f s", ms / 1_000.0)
}

private fun formatTime(timestampMs: Long): String =
    SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(timestampMs))

private fun shortId(id: String): String = "#" + id.takeLast(4)

private fun rawLogText(entries: List<TranslationLogEntry>): String =
    entries.joinToString("\n\n") { entry ->
        buildString {
            appendLine("===== [START: ${formatTime(entry.timestampMs)}] =====")
            appendLine(
                "${formatTime(entry.timestampMs)} batch ${shortId(entry.id)} " +
                    "(${entry.units} blocks) ${entry.outcome.lowercase()}",
            )
            entry.attempts.forEach { attempt ->
                appendLine(
                    "attempt ${attempt.attempt} [${outcomeTag(attempt.outcome)}] " +
                        formatDuration(attempt.durationMs) +
                        (attempt.httpStatus?.let { " HTTP $it" } ?: "") +
                        (attempt.error?.let { " $it" } ?: ""),
                )
            }
            appendLine("===== [STATUS] =====")
            appendLine(
                "${shortId(entry.id)} ${entry.outcome} " +
                    "(${entry.model ?: entry.provider}) ${formatDuration(entry.durationMs)}",
            )
            entry.host?.let { appendLine("Host: $it") }
            entry.error?.let { appendLine(it) }
        }.trimEnd()
    }

@Composable
fun TranslationLogsScreen(contentPadding: PaddingValues) {
    val liveEntries by TranslationLogStore.entries.collectAsState()
    var pausedSnapshot by remember { mutableStateOf<List<TranslationLogEntry>?>(null) }
    val entries = pausedSnapshot ?: liveEntries
    var filter by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<TranslationLogEntry?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val extra = LocalMiruExtraColors.current
    val clipboard = LocalClipboardManager.current

    val filtered = entries.filter { entry ->
        (filter == null || entry.outcome == filter) &&
            (query.isBlank() || listOfNotNull(
                entry.provider, entry.model, entry.keyLabel, entry.host,
                entry.error, entry.outcome,
            ).any { it.contains(query, ignoreCase = true) })
    }

    SettingsPage(contentPadding) {
        item(key = "live") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                modifier = Modifier.fillMaxWidth().padding(horizontal = MiruSpace.Xs),
            ) {
                Column(Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MiruSpace.S),
                    ) {
                        Text(
                            text = stringResource(R.string.st_tr_logs_live),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(
                                R.string.st_tr_logs_sessions_fmt,
                                entries.size,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = extra.muted,
                        )
                    }
                    Text(
                        text = stringResource(R.string.st_tr_logs_stream_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = extra.muted,
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.clickable {
                        pausedSnapshot = if (pausedSnapshot == null) liveEntries else null
                    },
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(MiruSpace.Xs),
                        modifier = Modifier.padding(
                            horizontal = MiruSpace.M,
                            vertical = MiruSpace.S,
                        ),
                    ) {
                        Icon(
                            imageVector = if (pausedSnapshot == null) {
                                Icons.Filled.Pause
                            } else {
                                Icons.Filled.PlayArrow
                            },
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = stringResource(
                                if (pausedSnapshot == null) {
                                    R.string.st_tr_logs_pause
                                } else {
                                    R.string.st_tr_logs_resume
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }
        item(key = "search") {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null)
                },
                placeholder = {
                    Text(stringResource(R.string.st_tr_logs_search_hint))
                },
                shape = RoundedCornerShape(50),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                    focusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        item(key = "filters") {
            Row(
                horizontalArrangement = Arrangement.spacedBy(MiruSpace.S),
                modifier = Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = MiruSpace.Xs),
            ) {
                LogFilterChip(
                    label = stringResource(R.string.st_tr_logs_filter_all),
                    dot = null,
                    selected = filter == null,
                    onClick = { filter = null },
                )
                LogFilterChip(
                    label = stringResource(R.string.st_tr_log_success),
                    dot = LogSuccess,
                    selected = filter == TranslationLogOutcome.SUCCESS.name,
                    onClick = { filter = TranslationLogOutcome.SUCCESS.name },
                )
                LogFilterChip(
                    label = stringResource(R.string.st_tr_log_failed),
                    dot = LogFailed,
                    selected = filter == TranslationLogOutcome.FAILED.name,
                    onClick = { filter = TranslationLogOutcome.FAILED.name },
                )
                LogFilterChip(
                    label = stringResource(R.string.st_tr_log_timeout),
                    dot = LogTimeout,
                    selected = filter == TranslationLogOutcome.TIMEOUT.name,
                    onClick = { filter = TranslationLogOutcome.TIMEOUT.name },
                )
                LogFilterChip(
                    label = stringResource(R.string.st_tr_log_cache),
                    dot = LogCache,
                    selected = filter == TranslationLogOutcome.CACHE.name,
                    onClick = { filter = TranslationLogOutcome.CACHE.name },
                )
            }
        }
        item(key = "terminal") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = miruCardSurface(),
                shadowElevation = miruCardElevation(),
                border = miruCardBorder(),
                tonalElevation = 0.dp,
            ) {
                Column(Modifier.padding(MiruSpace.L)) {
                    if (filtered.isEmpty()) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth()
                                .padding(vertical = MiruSpace.Xl),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Terminal,
                                contentDescription = null,
                                tint = extra.muted,
                                modifier = Modifier.size(32.dp),
                            )
                            Spacer(Modifier.height(MiruSpace.S))
                            Text(
                                text = stringResource(
                                    if (entries.isEmpty()) {
                                        R.string.st_tr_logs_empty
                                    } else {
                                        R.string.st_tr_logs_no_match
                                    },
                                ),
                                style = MaterialTheme.typography.bodyMedium
                                    .copy(fontFamily = FontFamily.Monospace),
                                color = extra.muted,
                            )
                        }
                    }
                    filtered.forEachIndexed { index, entry ->
                        if (index > 0) {
                            Spacer(Modifier.height(MiruSpace.M))
                            MiruRowDivider()
                            Spacer(Modifier.height(MiruSpace.M))
                        }
                        TerminalLogBlock(entry = entry, onClick = { selected = entry })
                    }
                }
            }
        }
        item(key = "stream-actions") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = miruCardBorder(),
                tonalElevation = 0.dp,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                    modifier = Modifier.padding(MiruSpace.L),
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(MiruSpace.Xs),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AutoAwesome,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.st_tr_logs_stream_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Text(
                            text = stringResource(R.string.st_tr_logs_stream_keep),
                            style = MaterialTheme.typography.bodySmall,
                            color = extra.muted,
                        )
                        Spacer(Modifier.height(MiruSpace.S))
                        Button(
                            shape = RoundedCornerShape(50),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                            onClick = {
                                clipboard.setText(AnnotatedString(rawLogText(filtered)))
                            },
                            enabled = filtered.isNotEmpty(),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.size(MiruSpace.Xs))
                            Text(stringResource(R.string.st_tr_logs_copy_raw))
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.errorContainer,
                    ) {
                        IconButton(
                            onClick = { confirmClear = true },
                            enabled = entries.isNotEmpty(),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = stringResource(R.string.st_tr_logs_clear),
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
            }
        }
    }

    selected?.let { entry ->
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
private fun TerminalLogBlock(entry: TranslationLogEntry, onClick: () -> Unit) {
    val extra = LocalMiruExtraColors.current
    val color = outcomeColor(entry.outcome)
    val mono = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace, lineHeight = 19.sp)
    Column(
        verticalArrangement = Arrangement.spacedBy(MiruSpace.Xs),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
    ) {
        Text(
            text = "===== [START: ${formatTime(entry.timestampMs)}] =====",
            style = mono,
            color = extra.muted,
        )
        Text(
            text = "${formatTime(entry.timestampMs)} batch ${shortId(entry.id)}" +
                if (entry.units > 0) " (${entry.units} blocks) sending..." else " sending...",
            style = mono,
            color = MaterialTheme.colorScheme.onSurface,
        )
        entry.attempts.forEach { attempt ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MiruSpace.S),
            ) {
                Text(
                    text = "${formatTime(entry.timestampMs)} #${attempt.attempt}",
                    style = mono,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(MiruRadius.Split))
                        .background(outcomeColor(attempt.outcome).copy(alpha = 0.16f))
                        .padding(horizontal = MiruSpace.Xs, vertical = 1.dp),
                ) {
                    Text(
                        text = outcomeTag(attempt.outcome),
                        style = MaterialTheme.typography.labelSmall
                            .copy(fontFamily = FontFamily.Monospace),
                        color = outcomeColor(attempt.outcome),
                    )
                }
                Text(
                    text = listOfNotNull(
                        formatDuration(attempt.durationMs),
                        attempt.httpStatus?.toString(),
                        attempt.keyLabel,
                    ).joinToString(" · "),
                    style = mono,
                    color = extra.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            attempt.error?.takeIf { it.isNotBlank() }?.let { error ->
                Text(text = error, style = mono, color = LogFailed, maxLines = 2)
            }
        }
        Text(
            text = "===== [STATUS] =====",
            style = mono,
            color = extra.muted,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MiruSpace.Xs),
        ) {
            Text(
                text = shortId(entry.id),
                style = mono,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(text = outcomeLabel(entry.outcome), style = mono, color = color)
            Text(
                text = "(${(entry.model ?: providerLabel(entry.provider)).uppercase()})",
                style = mono,
                color = extra.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "Total: ${entry.units} blocks | ${entry.chars}c | " +
                formatDuration(entry.durationMs),
            style = mono,
            color = color,
        )
        entry.host?.let { host ->
            Text(text = "Host: $host", style = mono, color = extra.muted)
        }
        entry.keyLabel?.let { key ->
            Text(text = "Key: $key", style = mono, color = extra.muted)
        }
        Text(
            text = when (entry.outcome) {
                TranslationLogOutcome.SUCCESS.name,
                TranslationLogOutcome.CACHE.name -> "=====[DONE]====="
                TranslationLogOutcome.RUNNING.name -> "=====[RUNNING]====="
                else -> "=====[${entry.outcome}]====="
            },
            style = mono,
            color = color,
        )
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

@Composable
private fun LogFilterChip(
    label: String,
    dot: Color?,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainer
        },
        border = miruCardBorder(),
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MiruSpace.Xs),
            modifier = Modifier.padding(horizontal = MiruSpace.M, vertical = MiruSpace.Xs),
        ) {
            if (dot != null) {
                Box(
                    Modifier.size(8.dp).clip(CircleShape).background(dot),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
        }
    }
}
