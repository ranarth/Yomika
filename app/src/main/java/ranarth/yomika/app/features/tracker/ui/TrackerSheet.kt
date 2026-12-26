package ranarth.yomika.app.features.tracker.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import ranarth.yomika.app.R
import ranarth.yomika.app.features.tracker.data.TrackSearchResult
import ranarth.yomika.app.features.tracker.data.TrackerClients
import ranarth.yomika.app.features.tracker.data.TrackerService
import ranarth.yomika.app.features.tracker.data.searchWithFallback
import ranarth.yomika.app.features.tracker.data.TrackEntry
import ranarth.yomika.app.features.tracker.data.TrackStatus
import ranarth.yomika.app.features.tracker.data.TrackerScore
import ranarth.yomika.app.features.tracker.data.TrackerStore
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruButton
import ranarth.yomika.uikit.MiruButtonStyle
import ranarth.yomika.uikit.MiruRadius
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.MiruTextField
import ranarth.yomika.uikit.miruCardBorder
import ranarth.yomika.uikit.miruCardElevation
import ranarth.yomika.uikit.miruModalSurface
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

// Stitch "Book Detail & MAL Tracker" modal, element for element: floating
// rounded card (16dp side margins), drag handle, MAL badge + title +
// "MyAnimeList · Synced as …" + X header, one bordered 3+2 grid
// (STATUS | CHAPTER | SCORE / START DATE | FINISH DATE), inline status
// picker under the grid, Cancel / ✓ Save & Update pills. Colors follow
// the active theme; only the MAL badge keeps its brand blue. Tap the
// title to search/match on MyAnimeList (Mihon flow).
/**
 * Book Detail Tracker shortcut: Select tracker first (all nine Mihon
 * services with linked/login state), then the picked service's dialog.
 */
@Composable
fun TrackerSheet(
    bookUrl: String,
    bookTitle: String,
    bookAuthor: String = "",
    readChapter: Int,
    onClose: () -> Unit,
) {
    var service by remember { mutableStateOf<TrackerService?>(null) }
    val picked = service
    if (picked == null) {
        SelectTrackerDialog(
            bookUrl = bookUrl,
            bookTitle = bookTitle,
            onPick = { service = it },
            onClose = onClose,
        )
    } else {
        ServiceTrackerDialog(
            service = picked,
            bookUrl = bookUrl,
            bookTitle = bookTitle,
            bookAuthor = bookAuthor,
            readChapter = readChapter,
            onBack = { service = null },
            onClose = onClose,
        )
    }
}

@Composable
private fun SelectTrackerDialog(
    bookUrl: String,
    bookTitle: String,
    onPick: (TrackerService) -> Unit,
    onClose: () -> Unit,
) {
    val state by TrackerStore.state.collectAsState()
    val extra = LocalMiruExtraColors.current
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MiruSpace.L),
            shape = RoundedCornerShape(MiruRadius.Dialog),
            color = miruModalSurface(),
            shadowElevation = miruCardElevation(),
            border = miruCardBorder(),
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(
                    start = MiruSpace.L, end = MiruSpace.L,
                    top = MiruSpace.M, bottom = MiruSpace.L,
                ),
                verticalArrangement = Arrangement.spacedBy(MiruSpace.S),
            ) {
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            stringResource(R.string.trk_select_tracker),
                            style = TextStyle(
                                fontSize = 16.sp, fontWeight = FontWeight.Bold,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            bookTitle,
                            style = TextStyle(fontSize = 12.sp),
                            color = extra.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.st_cancel),
                            tint = extra.muted,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
                Column(
                    verticalArrangement = Arrangement.spacedBy(MiruSpace.Xs),
                    modifier = Modifier
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    TrackerService.entries.forEach { service ->
                        val account = state.account(service)
                        val entry = state.entryFor(bookUrl, service)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(MiruRadius.Xl))
                                .background(
                                    MaterialTheme.colorScheme.surfaceContainerLow,
                                )
                                .clickable(role = Role.Button) { onPick(service) }
                                .padding(MiruSpace.M),
                        ) {
                            ServiceBadge(service.badge, Color(service.brandColor))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    service.displayName,
                                    style = MaterialTheme.typography.bodyMedium
                                        .copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    when {
                                        entry != null -> stringResource(
                                            R.string.trk_linked_title,
                                            entry.remoteTitle,
                                        )
                                        account.connected ->
                                            account.username.ifBlank {
                                                stringResource(R.string.trk_connected)
                                            }
                                        else -> stringResource(
                                            R.string.trk_not_connected,
                                        )
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = extra.muted,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (entry != null) {
                                Icon(
                                    Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF4CAF50),
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ServiceTrackerDialog(
    service: TrackerService,
    bookUrl: String,
    bookTitle: String,
    bookAuthor: String = "",
    readChapter: Int,
    onBack: () -> Unit,
    onClose: () -> Unit,
) {
    val state by TrackerStore.state.collectAsState()
    val account = state.account(service)
    val client = TrackerClients.client(service)
    val existing = state.entryFor(bookUrl, service)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val extra = LocalMiruExtraColors.current

    var searching by remember { mutableStateOf(existing == null) }
    var query by remember { mutableStateOf(bookTitle) }
    var results by remember { mutableStateOf<List<TrackSearchResult>>(emptyList()) }
    var searchBusy by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var fallbackNote by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<TrackSearchResult?>(null) }

    var remoteId by remember { mutableStateOf(existing?.remoteId.orEmpty()) }
    var remoteTitle by remember { mutableStateOf(existing?.remoteTitle ?: bookTitle) }
    var showConnect by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf(existing?.status ?: TrackStatus.Reading) }
    var statusPickerOpen by remember { mutableStateOf(false) }
    var chapterText by remember {
        mutableStateOf((existing?.chapter ?: readChapter).toString())
    }
    var scoreText by remember {
        mutableStateOf(
            (existing?.score ?: 0.0).takeIf { it > 0 }
                ?.let(TrackerScore::format) ?: "",
        )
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
            runCatching {
                        client?.searchWithFallback(searchedQuery, bookAuthor)
                            ?: error("unsupported")
                    }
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
        if (account.connected && existing == null) runSearch()
    }

    fun applyResult(result: TrackSearchResult) {
        selected = result
        remoteId = result.id
        remoteTitle = result.title
        result.listStatus?.let { status = it }
        if (result.listChapter > 0) chapterText = result.listChapter.toString()
        if (result.listScore > 0) {
            // MAL reports the rounded integer; keep our local decimal for
            // the same entry instead of overwriting 8.5 with 9.
            val local = if (existing?.remoteId == result.id) existing.score else 0.0
            scoreText = TrackerScore.format(
                TrackerScore.mergeRemote(local, result.listScore),
            )
        }
        if (result.listStartDate.isNotBlank()) startDate = result.listStartDate
        if (result.listFinishDate.isNotBlank()) finishDate = result.listFinishDate
    }

    fun cancel() {
        if (searching && existing != null) searching = false else onBack()
    }

    fun primaryAction() {
        when {
            !account.connected -> showConnect = true
            searching -> searching = false
            else -> {
                saving = true
                error = ""
                val entry = TrackEntry(
                    bookUrl = bookUrl,
                    service = service,
                    remoteId = remoteId,
                    remoteTitle = remoteTitle,
                    status = status,
                    chapter = (chapterText.toIntOrNull() ?: 0).coerceAtLeast(0),
                    score = TrackerScore.parse(scoreText),
                    startDate = startDate,
                    finishDate = finishDate,
                )
                scope.launch {
                    runCatching {
                            client?.updateListStatus(entry) ?: error("unsupported")
                        }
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
        }
    }

    Dialog(
        onDismissRequest = ::cancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MiruSpace.L),
            shape = RoundedCornerShape(MiruRadius.Dialog),
            color = miruModalSurface(),
            shadowElevation = miruCardElevation(),
            border = miruCardBorder(),
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(
                    start = MiruSpace.L,
                    end = MiruSpace.L,
                    top = MiruSpace.M,
                    bottom = MiruSpace.L,
                ),
                verticalArrangement = Arrangement.spacedBy(MiruSpace.M),
            ) {
                // Drag handle (Stitch w-9 h-1).
                Box(
                    Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(50))
                        .background(MaterialTheme.colorScheme.outlineVariant),
                )

                // Header: MAL badge + title/subtitle + X. No "Tracker"
                // heading, no duplicate synced line.
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(MiruRadius.BadgeLarge))
                            .background(Color(service.brandColor)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            service.badge,
                            style = TextStyle(
                                fontSize = 12.sp,
                                fontWeight = FontWeight.ExtraBold,
                            ),
                            color = Color.White,
                        )
                    }
                    // No clip on this column: clipping the clickable area
                    // cut the first glyph / top of long bold titles. The
                    // start/top padding keeps text clear of the badge and
                    // drag handle instead.
                    Column(
                        Modifier
                            .weight(1f)
                            .clickable(
                                enabled = account.connected && !searching,
                                role = Role.Button,
                            ) {
                                query = remoteTitle
                                searching = true
                            }
                            .padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                    ) {
                        Text(
                            if (searching || !account.connected) bookTitle else remoteTitle,
                            style = TextStyle(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 18.sp,
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            when {
                                !account.connected ->
                                    stringResource(R.string.trk_not_connected)
                                searching || remoteId.isNotBlank() ->
                                    stringResource(
                                        R.string.trk_synced_as_service,
                                        service.displayName,
                                        account.username,
                                    )
                                else -> stringResource(
                                    R.string.trk_not_linked_service,
                                    service.displayName,
                                )
                            },
                            style = TextStyle(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                            ),
                            color = extra.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onClose),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.st_cancel),
                            tint = extra.muted,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                when {
                    !account.connected -> {
                        Text(
                            stringResource(
                                R.string.trk_not_linked_service,
                                service.displayName,
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = extra.muted,
                        )
                    }
                    searching -> SearchContent(
                        service = service,
                        query = query,
                        onQueryChange = { query = it },
                        onSearch = ::runSearch,
                        searchBusy = searchBusy,
                        searched = searched,
                        fallbackNote = fallbackNote,
                        results = results,
                        selectedId = selected?.id,
                        onPick = ::applyResult,
                    )
                    else -> {
                        TrackerGrid(
                            status = status,
                            onStatusTap = { statusPickerOpen = !statusPickerOpen },
                            chapterText = chapterText,
                            onChapterChange = { input ->
                                chapterText = input.filter(Char::isDigit).take(6)
                            },
                            onStepChapter = { delta ->
                                val next = ((chapterText.toIntOrNull() ?: 0) + delta)
                                    .coerceAtLeast(0)
                                chapterText = next.toString()
                            },
                            scoreText = scoreText,
                            onScoreChange = { input ->
                                scoreText = TrackerScore.sanitizeInput(input)
                            },
                            startDate = startDate,
                            finishDate = finishDate,
                            onStartTap = { dateTarget = "start" },
                            onFinishTap = { dateTarget = "finish" },
                        )
                        if (statusPickerOpen) {
                            StatusPicker(
                                status = status,
                                onPick = { picked ->
                                    status = picked
                                    if (picked == TrackStatus.Complete &&
                                        finishDate.isBlank()
                                    ) {
                                        finishDate = LocalDate.now().toString()
                                    }
                                    statusPickerOpen = false
                                },
                            )
                        }
                    }
                }

                if (error.isNotBlank()) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                // Cancel / ✓ Save & Update, equal pills (Stitch grid-cols-2).
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    TrackerPillButton(
                        label = stringResource(R.string.st_cancel),
                        primary = false,
                        enabled = !saving,
                        busy = false,
                        showCheck = false,
                        onClick = ::cancel,
                        modifier = Modifier.weight(1f),
                    )
                    TrackerPillButton(
                        label = when {
                            !account.connected -> stringResource(
                                R.string.trk_login_service, service.displayName,
                            )
                            searching -> stringResource(R.string.trk_track)
                            else -> stringResource(R.string.trk_save_update)
                        },
                        primary = true,
                        enabled = !saving &&
                            (!account.connected ||
                                if (searching) selected != null
                                else remoteId.isNotBlank()),
                        busy = saving,
                        showCheck = account.connected,
                        onClick = ::primaryAction,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    if (showConnect) {
        TrackerConnectDialog(
            service = service,
            onDismiss = { showConnect = false },
            onConnected = { showConnect = false },
        )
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

// The Stitch segmented grid: one bordered rounded card, hairline dividers
// between cells, small uppercase muted labels over semibold values.
@Composable
private fun TrackerGrid(
    status: TrackStatus,
    onStatusTap: () -> Unit,
    chapterText: String,
    onChapterChange: (String) -> Unit,
    onStepChapter: (Int) -> Unit,
    scoreText: String,
    onScoreChange: (String) -> Unit,
    startDate: String,
    finishDate: String,
    onStartTap: () -> Unit,
    onFinishTap: () -> Unit,
) {
    val extra = LocalMiruExtraColors.current
    val divider = MaterialTheme.colorScheme.outlineVariant
    val shape = RoundedCornerShape(MiruRadius.Card)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, divider, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            // STATUS (tap opens the inline picker, no chevron).
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(role = Role.Button, onClick = onStatusTap)
                    .padding(10.dp),
            ) {
                GridLabel(stringResource(R.string.trk_status))
                Spacer(Modifier.height(2.dp))
                Text(
                    statusLabel(status),
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            GridDivider(vertical = true)
            // CHAPTER with small circular accent-soft steppers.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(10.dp),
            ) {
                GridLabel(stringResource(R.string.trk_chapter))
                Spacer(Modifier.height(2.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    StepButton(increment = false) { onStepChapter(-1) }
                    BasicTextField(
                        value = chapterText,
                        onValueChange = onChapterChange,
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                        ),
                        textStyle = TextStyle(
                            fontSize = 13.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                        ),
                        cursorBrush = SolidColor(extra.accent),
                        modifier = Modifier.width(36.dp),
                    )
                    StepButton(increment = true) { onStepChapter(1) }
                }
            }
            GridDivider(vertical = true)
            // SCORE, direct inline input.
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(10.dp),
            ) {
                GridLabel(stringResource(R.string.trk_score))
                Spacer(Modifier.height(2.dp))
                BasicTextField(
                    value = scoreText,
                    onValueChange = onScoreChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                    ),
                    textStyle = TextStyle(
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    ),
                    cursorBrush = SolidColor(extra.accent),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.Center) {
                            if (scoreText.isEmpty()) {
                                Text(
                                    "0.0 - 10",
                                    style = TextStyle(
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                    ),
                                    color = extra.muted,
                                )
                            }
                            inner()
                        }
                    },
                )
            }
        }
        GridDivider(vertical = false)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min),
        ) {
            DateCell(
                label = stringResource(R.string.trk_start_date),
                value = startDate,
                onClick = onStartTap,
                modifier = Modifier.weight(1f),
            )
            GridDivider(vertical = true)
            DateCell(
                label = stringResource(R.string.trk_finish_date),
                value = finishDate,
                onClick = onFinishTap,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun GridLabel(text: String) {
    Text(
        text.uppercase(),
        style = TextStyle(
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.8.sp,
        ),
        color = LocalMiruExtraColors.current.muted,
        textAlign = TextAlign.Center,
        maxLines = 1,
    )
}

@Composable
private fun GridDivider(vertical: Boolean) {
    val color = MaterialTheme.colorScheme.outlineVariant
    if (vertical) {
        Box(
            Modifier
                .fillMaxHeight()
                .width(1.dp)
                .background(color),
        )
    } else {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(color),
        )
    }
}

@Composable
private fun StepButton(increment: Boolean, onClick: () -> Unit) {
    val extra = LocalMiruExtraColors.current
    Box(
        modifier = Modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(extra.accent.copy(alpha = 0.12f))
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            if (increment) Icons.Filled.Add else Icons.Filled.Remove,
            contentDescription = null,
            tint = extra.accent,
            modifier = Modifier.size(13.dp),
        )
    }
}

@Composable
private fun DateCell(
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = LocalMiruExtraColors.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = modifier
            .fillMaxHeight()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(10.dp),
    ) {
        GridLabel(label)
        Spacer(Modifier.height(2.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                formatTrackerDate(value),
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                color = if (value.isBlank()) {
                    extra.muted
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
            )
            Icon(
                Icons.Filled.DateRange,
                contentDescription = null,
                tint = extra.muted,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

// Stored yyyy-MM-dd, shown mm/dd/yyyy like the Stitch date inputs.
private fun formatTrackerDate(value: String): String {
    val date = runCatching { LocalDate.parse(value) }.getOrNull()
        ?: return "mm/dd/yyyy"
    return "%02d/%02d/%04d".format(date.monthValue, date.dayOfMonth, date.year)
}

// Inline status picker under the grid (Stitch order: Reading, Complete,
// Plan to read), selected option filled with the theme accent.
@Composable
private fun StatusPicker(status: TrackStatus, onPick: (TrackStatus) -> Unit) {
    val extra = LocalMiruExtraColors.current
    val shape = RoundedCornerShape(MiruRadius.Card)
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .padding(6.dp),
    ) {
        listOf(
            TrackStatus.Reading,
            TrackStatus.Complete,
            TrackStatus.PlanToRead,
        ).forEach { option ->
            val selected = option == status
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(MiruRadius.Inner))
                    .background(if (selected) extra.accent else Color.Transparent)
                    .clickable(role = Role.Button) { onPick(option) }
                    .padding(horizontal = MiruSpace.S, vertical = MiruSpace.S),
            ) {
                Text(
                    statusLabel(option),
                    style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold),
                    color = if (selected) {
                        extra.onAccent
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun statusLabel(status: TrackStatus): String = stringResource(
    when (status) {
        TrackStatus.Reading -> R.string.trk_status_reading
        TrackStatus.PlanToRead -> R.string.trk_status_plan
        TrackStatus.Complete -> R.string.trk_status_complete
    },
)

// Stitch action pills: 40dp, Cancel on the input surface, primary on the
// theme accent with a check glyph.
@Composable
private fun TrackerPillButton(
    label: String,
    primary: Boolean,
    enabled: Boolean,
    busy: Boolean,
    showCheck: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extra = LocalMiruExtraColors.current
    val backing = if (primary) {
        extra.accent
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val ink = if (primary) extra.onAccent else extra.muted
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(
            6.dp,
            Alignment.CenterHorizontally,
        ),
        modifier = modifier
            .height(40.dp)
            .clip(RoundedCornerShape(50))
            .background(if (enabled || busy) backing else backing.copy(alpha = 0.4f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = MiruSpace.M),
    ) {
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(16.dp),
                color = ink,
                strokeWidth = 2.dp,
            )
        } else if (showCheck) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                tint = ink,
                modifier = Modifier.size(17.dp),
            )
        }
        Text(
            label,
            style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold),
            color = ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SearchContent(
    service: TrackerService,
    query: String,
    onQueryChange: (String) -> Unit,
    onSearch: () -> Unit,
    searchBusy: Boolean,
    searched: Boolean,
    fallbackNote: String,
    results: List<TrackSearchResult>,
    selectedId: String?,
    onPick: (TrackSearchResult) -> Unit,
) {
    val extra = LocalMiruExtraColors.current
    Column(verticalArrangement = Arrangement.spacedBy(MiruSpace.S)) {
        MiruTextField(
            value = query,
            onValueChange = onQueryChange,
            label = stringResource(R.string.trk_search_title),
            placeholder = stringResource(
                R.string.trk_search_hint_service, service.displayName,
            ),
            leadingIcon = {
                Icon(Icons.Filled.Search, contentDescription = null, tint = extra.muted)
            },
            trailing = {
                MiruButton(
                    onClick = onSearch,
                    style = MiruButtonStyle.Primary,
                    enabled = query.isNotBlank() && !searchBusy,
                ) { Text(stringResource(R.string.trk_search_title)) }
            },
            modifier = Modifier.fillMaxWidth(),
        )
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
                stringResource(
                    R.string.trk_no_results_service, service.displayName,
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = extra.muted,
            )
        }
        if (results.isNotEmpty()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(MiruSpace.S),
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                results.forEach { result ->
                    SearchResultCard(
                        result = result,
                        selected = selectedId == result.id,
                        onClick = { onPick(result) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchResultCard(
    result: TrackSearchResult,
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
