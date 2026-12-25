package ranarth.yomika.app.features.tracker.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import ranarth.yomika.app.R
import ranarth.yomika.app.features.tracker.data.MalApi
import ranarth.yomika.app.features.tracker.data.MalSearchResult
import ranarth.yomika.app.features.tracker.data.TrackEntry
import ranarth.yomika.app.features.tracker.data.TrackStatus
import ranarth.yomika.app.features.tracker.data.TrackerStore
import ranarth.yomika.uikit.AppBottomSheet
import ranarth.yomika.uikit.ChipOption
import ranarth.yomika.uikit.ChipRow
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruButton
import ranarth.yomika.uikit.MiruButtonStyle
import ranarth.yomika.uikit.MiruRadius
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.MiruTextField
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

// Stitch "Book Detail & MAL Tracker" sheet + Mihon search flow: tap the
// title to search/match on MyAnimeList, then status / chapter / score /
// dates sync back on Save & Update.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackerSheet(
    bookUrl: String,
    bookTitle: String,
    bookAuthor: String = "",
    readChapter: Int,
    onClose: () -> Unit,
) {
    val state by TrackerStore.state.collectAsState()
    val existing = state.entries[bookUrl]
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extra = LocalMiruExtraColors.current

    var searching by remember { mutableStateOf(existing == null) }
    var query by remember { mutableStateOf(bookTitle) }
    var results by remember { mutableStateOf<List<MalSearchResult>>(emptyList()) }
    var searchBusy by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var fallbackNote by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<MalSearchResult?>(null) }

    var malId by remember { mutableStateOf(existing?.malId ?: 0L) }
    var malTitle by remember { mutableStateOf(existing?.malTitle ?: bookTitle) }
    var status by remember { mutableStateOf(existing?.status ?: TrackStatus.Reading) }
    var chapter by remember {
        mutableIntStateOf(existing?.chapter ?: readChapter)
    }
    var scoreText by remember {
        mutableStateOf((existing?.score ?: 0).takeIf { it > 0 }?.toString() ?: "")
    }
    var startDate by remember { mutableStateOf(existing?.startDate.orEmpty()) }
    var finishDate by remember { mutableStateOf(existing?.finishDate.orEmpty()) }
    var dateTarget by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    fun runSearch() {
        if (query.isBlank() || searchBusy) return
        searchBusy = true
        error = ""
        fallbackNote = ""
        val searchedQuery = query
        scope.launch {
            // Exact title, then normalized/shorter titles, then the Book
            // Detail author — same fallback for every plugin.
            runCatching { MalApi.searchWithFallback(searchedQuery, bookAuthor) }
                .onSuccess { outcome ->
                    results = outcome.results
                    searched = true
                    fallbackNote = when {
                        outcome.results.isEmpty() -> ""
                        outcome.viaAuthor -> context.getString(
                            R.string.trk_author_results, outcome.matchedQuery,
                        )
                        !outcome.matchedQuery.equals(searchedQuery.trim(), true) ->
                            context.getString(
                                R.string.trk_fallback_results, outcome.matchedQuery,
                            )
                        else -> ""
                    }
                }
                .onFailure { error = it.message.orEmpty() }
            searchBusy = false
        }
    }

    // Mihon-style: an unlinked book searches immediately on open.
    LaunchedEffect(Unit) {
        if (state.connected && existing == null) runSearch()
    }

    fun applyResult(result: MalSearchResult) {
        selected = result
        malId = result.id
        malTitle = result.title
        result.listStatus?.let { status = it }
        if (result.listChapter > 0) chapter = result.listChapter
        if (result.listScore > 0) scoreText = result.listScore.toString()
        if (result.listStartDate.isNotBlank()) startDate = result.listStartDate
        if (result.listFinishDate.isNotBlank()) finishDate = result.listFinishDate
    }

    AppBottomSheet(
        title = stringResource(R.string.st_tracker),
        description = if (state.connected) {
            stringResource(R.string.trk_synced_as, state.username)
        } else {
            stringResource(R.string.trk_not_connected)
        },
        onClose = onClose,
        onDismissAttempt = {
            if (searching && existing != null) {
                searching = false
                true
            } else {
                false
            }
        },
        doneLabel = if (searching) {
            stringResource(R.string.trk_track)
        } else {
            stringResource(R.string.trk_save_update)
        },
        doneEnabled = state.connected && !saving &&
            (if (searching) selected != null else malId > 0),
        doneBusy = saving,
        onDone = {
            if (searching) {
                searching = false
            } else {
                saving = true
                error = ""
                val entry = TrackEntry(
                    bookUrl = bookUrl,
                    malId = malId,
                    malTitle = malTitle,
                    status = status,
                    chapter = chapter.coerceAtLeast(0),
                    score = scoreText.toIntOrNull()?.coerceIn(0, 10) ?: 0,
                    startDate = startDate,
                    finishDate = if (status == TrackStatus.Complete) finishDate else "",
                )
                scope.launch {
                    runCatching { MalApi.updateListStatus(entry) }
                        .onSuccess {
                            TrackerStore.saveEntry(entry)
                            Toast.makeText(
                                context,
                                context.getString(R.string.trk_saved),
                                Toast.LENGTH_SHORT,
                            ).show()
                            onClose()
                        }
                        .onFailure {
                            error = context.getString(
                                R.string.trk_save_failed,
                                it.message.orEmpty(),
                            )
                        }
                    saving = false
                }
            }
        },
    ) {
        if (!state.connected) {
            MiruButton(
                onClick = {
                    val url = TrackerStore.beginLogin()
                    if (url == null) {
                        error = context.getString(R.string.trk_client_missing)
                    } else {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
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
        } else if (searching) {
            MiruTextField(
                value = query,
                onValueChange = { query = it },
                label = stringResource(R.string.trk_search_title),
                placeholder = stringResource(R.string.trk_search_hint),
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = extra.muted)
                },
                trailing = {
                    MiruButton(
                        onClick = ::runSearch,
                        style = MiruButtonStyle.Primary,
                        enabled = query.isNotBlank() && !searchBusy,
                    ) { Text(stringResource(R.string.trk_search_title)) }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(MiruSpace.M))
            when {
                searchBusy -> Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MiruSpace.S),
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    Text(
                        stringResource(R.string.trk_searching),
                        style = MaterialTheme.typography.bodyMedium,
                        color = extra.muted,
                    )
                }
                fallbackNote.isNotBlank() -> Text(
                    fallbackNote,
                    style = MaterialTheme.typography.bodyMedium,
                    color = extra.muted,
                )
                searched && results.isEmpty() -> Text(
                    stringResource(R.string.trk_no_results),
                    style = MaterialTheme.typography.bodyMedium,
                    color = extra.muted,
                )
            }
            if (fallbackNote.isNotBlank() && results.isNotEmpty()) {
                Spacer(Modifier.height(MiruSpace.S))
            }
            results.forEach { result ->
                SearchResultCard(
                    result = result,
                    selected = selected?.id == result.id,
                    onClick = { applyResult(result) },
                )
                Spacer(Modifier.height(MiruSpace.S))
            }
        } else {
            // Linked title header; tap re-opens the manual search.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(MiruRadius.Xl))
                    .clickable(role = Role.Button) {
                        query = malTitle
                        searching = true
                    }
                    .padding(vertical = MiruSpace.S),
            ) {
                ServiceBadge("MAL", Color(0xFF2E51A2))
                Column(Modifier.weight(1f)) {
                    Text(
                        malTitle,
                        style = MaterialTheme.typography.bodyLarge
                            .copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        if (malId > 0) {
                            stringResource(R.string.trk_synced_as, state.username)
                        } else {
                            stringResource(R.string.trk_not_linked)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = extra.muted,
                    )
                }
                Icon(Icons.Filled.Search, contentDescription = null, tint = extra.accent)
            }
            Spacer(Modifier.height(MiruSpace.M))
            Text(
                stringResource(R.string.trk_status),
                style = MaterialTheme.typography.labelLarge
                    .copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(MiruSpace.S))
            ChipRow(
                options = listOf(
                    ChipOption(
                        TrackStatus.Reading.name,
                        stringResource(R.string.trk_status_reading),
                    ),
                    ChipOption(
                        TrackStatus.PlanToRead.name,
                        stringResource(R.string.trk_status_plan),
                    ),
                    ChipOption(
                        TrackStatus.Complete.name,
                        stringResource(R.string.trk_status_complete),
                    ),
                ),
                selectedIds = setOf(status.name),
                onToggle = { name ->
                    status = TrackStatus.entries.first { it.name == name }
                    if (status == TrackStatus.Complete && finishDate.isBlank()) {
                        finishDate = LocalDate.now().toString()
                    }
                },
                pill = true,
                contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
            )
            Spacer(Modifier.height(MiruSpace.M))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        stringResource(R.string.trk_chapter),
                        style = MaterialTheme.typography.labelLarge
                            .copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { chapter = (chapter - 1).coerceAtLeast(0) },
                        ) {
                            Icon(Icons.Filled.Remove, contentDescription = null)
                        }
                        Text(
                            chapter.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        IconButton(onClick = { chapter += 1 }) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                        }
                    }
                }
                MiruTextField(
                    value = scoreText,
                    onValueChange = { input ->
                        scoreText = input.filter(Char::isDigit).take(2)
                    },
                    label = stringResource(R.string.trk_score),
                    placeholder = "0–10",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(120.dp),
                )
            }
            Spacer(Modifier.height(MiruSpace.M))
            DateRow(
                label = stringResource(R.string.trk_start_date),
                value = startDate,
                onClick = { dateTarget = "start" },
                modifier = Modifier.fillMaxWidth(),
            )
            if (status == TrackStatus.Complete) {
                Spacer(Modifier.height(MiruSpace.S))
                DateRow(
                    label = stringResource(R.string.trk_finish_date),
                    value = finishDate,
                    onClick = { dateTarget = "finish" },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (existing != null) {
                Spacer(Modifier.height(MiruSpace.M))
                MiruButton(
                    onClick = {
                        TrackerStore.removeEntry(bookUrl)
                        onClose()
                    },
                    style = MiruButtonStyle.Text,
                ) { Text(stringResource(R.string.trk_unlink)) }
            }
        }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(MiruSpace.S))
            Text(
                error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }

    dateTarget?.let { target ->
        val initial = (if (target == "start") startDate else finishDate)
            .let { runCatching { LocalDate.parse(it) }.getOrNull() }
            ?: LocalDate.now()
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = initial.atStartOfDay(ZoneOffset.UTC)
                .toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { dateTarget = null },
            confirmButton = {
                MiruButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            val date = Instant.ofEpochMilli(millis)
                                .atZone(ZoneOffset.UTC).toLocalDate().toString()
                            if (target == "start") startDate = date else finishDate = date
                        }
                        dateTarget = null
                    },
                    style = MiruButtonStyle.Primary,
                ) { Text(stringResource(R.string.trk_pick_date)) }
            },
            dismissButton = {
                Row {
                    MiruButton(
                        onClick = {
                            if (target == "start") startDate = "" else finishDate = ""
                            dateTarget = null
                        },
                        style = MiruButtonStyle.Text,
                    ) { Text(stringResource(R.string.trk_clear_date)) }
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }
}

@Composable
private fun DateRow(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = LocalMiruExtraColors.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .clip(RoundedCornerShape(MiruRadius.Xl))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(MiruRadius.Xl))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = MiruSpace.L, vertical = MiruSpace.M),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium
                .copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        Text(
            value.ifBlank { "—" },
            style = MaterialTheme.typography.bodyMedium,
            color = if (value.isBlank()) extra.muted else extra.accent,
        )
    }
}

@Composable
private fun SearchResultCard(
    result: MalSearchResult,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val extra = LocalMiruExtraColors.current
    val shape = RoundedCornerShape(MiruRadius.Xl)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(
                if (selected) 2.dp else 1.dp,
                if (selected) extra.accent else MaterialTheme.colorScheme.outlineVariant,
                shape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(MiruSpace.M),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(MiruSpace.M)) {
            if (result.pictureUrl != null) {
                AsyncImage(
                    model = result.pictureUrl,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .width(64.dp)
                        .height(92.dp)
                        .clip(RoundedCornerShape(MiruRadius.BadgeLarge)),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    result.title,
                    style = MaterialTheme.typography.bodyLarge
                        .copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (result.authors.isNotBlank()) {
                    Text(
                        result.authors,
                        style = MaterialTheme.typography.bodySmall,
                        color = extra.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (result.mediaType.isNotBlank()) {
                    MetaLine("Type", result.mediaType.replace('_', ' '))
                }
                if (result.startDate.isNotBlank()) {
                    MetaLine("Started", result.startDate)
                }
                if (result.publishingStatus.isNotBlank()) {
                    MetaLine("Status", result.publishingStatus.replace('_', ' '))
                }
                result.mean?.let { mean ->
                    MetaLine("Score", "%.2f".format(mean))
                }
            }
            if (selected) {
                Icon(
                    Icons.Filled.CheckCircle,
                    contentDescription = null,
                    tint = extra.accent,
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape),
                )
            }
        }
        if (result.synopsis.isNotBlank()) {
            Spacer(Modifier.height(MiruSpace.S))
            Text(
                result.synopsis,
                style = MaterialTheme.typography.bodySmall,
                color = extra.muted,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MetaLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(MiruSpace.Xs)) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            value,
            style = MaterialTheme.typography.bodySmall,
            color = LocalMiruExtraColors.current.muted,
        )
    }
}
