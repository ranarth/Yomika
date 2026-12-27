package ranarth.yomika.app.features.settings.ui

import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ranarth.yomika.app.R
import ranarth.yomika.core.network.security.DohProviderId
import ranarth.yomika.core.network.security.isValidDohUrl
import ranarth.yomika.core.network.security.normalizeDohUrl
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.LocalMiruLocale
import ranarth.yomika.uikit.MiruSize
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.AppBottomSheet
import ranarth.yomika.uikit.MiruCompactButton
import ranarth.yomika.uikit.MiruRadius
import ranarth.yomika.uikit.MiruTextField
import ranarth.yomika.uikit.miruModalSurface
import ranarth.yomika.uikit.MiruRowDivider
import ranarth.yomika.uikit.SettingsHint
import ranarth.yomika.uikit.SettingsPage
import ranarth.yomika.uikit.SettingsSliderRow
import ranarth.yomika.uikit.SettingsSwitchRow
import ranarth.yomika.uikit.SettingsTextField
import ranarth.yomika.uikit.SettingsValueRow
import ranarth.yomika.app.features.settings.data.AppSettings
import ranarth.yomika.app.features.settings.data.BatteryOptimization
import ranarth.yomika.app.features.settings.data.BatteryOptimizationState
import ranarth.yomika.app.features.settings.data.StorageBucket
import ranarth.yomika.app.features.settings.data.StorageUsage
import ranarth.yomika.app.features.translation.data.LocalNetworkAccess
import kotlinx.coroutines.launch

// Network: scraper identity, Cloudflare, polite delays and the background-work
// (battery) switch. Mirrors NoveLA's section; the dead
// CLOUDFLARE_CHALLENGE_TIMEOUT key is intentionally absent, and WTR-Lab source
// options now live in the plugin's own settings sheet.
@Composable
fun NetworkSettingsScreen(contentPadding: PaddingValues) {
    val s = AppSettings
    val context = LocalContext.current
    val resources = LocalResources.current
    val lifecycleOwner = LocalLifecycleOwner.current
    // The system, not a saved flag, owns this state; refresh on every resume
    // (the opt-out dialog is a separate activity).
    var battery by remember(context) { mutableStateOf(BatteryOptimization.status(context)) }
    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                battery = BatteryOptimization.status(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // NoveLA rule: the header value must be plain Latin text.
    val uaError = if (s.userAgent.all { it.code in 0x20..0x7E }) {
        null
    } else {
        stringResource(R.string.st_network_ua_invalid)
    }
    // One entry point for the Android 17+ local-network grant: LAN repo,
    // translation and video all depend on it, and the row hides once granted.
    val localNetwork = rememberLocalNetworkGrant()
    val showLocalNetwork =
        Build.VERSION.SDK_INT >= LocalNetworkAccess.RequiredApi && !localNetwork.granted

    SettingsPage(contentPadding) {
        item(key = "requests") {
            SettingsSectionCard(
                title = stringResource(R.string.st_network_requests),
                description = stringResource(R.string.st_network_requests_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                SettingsSwitchRow(
                    title = stringResource(R.string.st_network_cloudflare),
                    subtitle = stringResource(R.string.st_network_cloudflare_desc),
                    checked = s.cloudflareBypass,
                    onChange = { s.cloudflareBypass = it },
                )
                MiruRowDivider()
                SettingsSwitchRow(
                    title = stringResource(R.string.st_network_cover_backfill),
                    subtitle = stringResource(R.string.st_network_cover_backfill_desc),
                    checked = s.catalogCoverBackfill,
                    onChange = { s.catalogCoverBackfill = it },
                )
                MiruRowDivider()
                SettingsTextField(
                    label = stringResource(R.string.st_network_ua),
                    value = s.userAgent,
                    onChange = { s.userAgent = it },
                    placeholder = stringResource(R.string.st_network_ua_empty),
                    tip = stringResource(R.string.st_network_ua_tip),
                    error = uaError,
                    singleLine = false,
                    maxLines = 3,
                )
                if (showLocalNetwork) {
                    MiruRowDivider()
                    SettingsValueRow(
                        title = stringResource(R.string.st_tr_local_network_allow),
                        subtitle = stringResource(
                            if (localNetwork.denied) {
                                R.string.st_net_local_network_denied
                            } else {
                                R.string.st_net_local_network_desc
                            },
                        ),
                        value = stringResource(R.string.st_tr_local_network_grant),
                        onClick = localNetwork.request,
                    )
                }
            }
        }
        item(key = "doh") {
            DohSettingsSection()
        }
        item(key = "delays") {
            SettingsSectionCard(
                title = stringResource(R.string.st_network_delays),
                description = stringResource(R.string.st_network_delays_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                SettingsSliderRow(
                    title = stringResource(R.string.st_network_download_delay),
                    subtitle = stringResource(R.string.st_network_download_delay_desc),
                    valueText = stringResource(R.string.st_ms_fmt, s.downloadDelayMs),
                    value = s.downloadDelayMs.toFloat(),
                    range = 0f..10_000f,
                    steps = 39,
                    onChange = { s.downloadDelayMs = it.toInt() },
                )
            }
        }
        item(key = "background") {
            SettingsSectionCard(
                title = stringResource(R.string.st_network_background),
                description = stringResource(R.string.st_network_battery_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                SettingsValueRow(
                    title = stringResource(R.string.st_network_battery),
                    subtitle = stringResource(
                        when (battery.state) {
                            BatteryOptimizationState.Ignored -> R.string.st_network_battery_off
                            BatteryOptimizationState.Optimized -> R.string.st_network_battery_on
                            BatteryOptimizationState.Unsupported ->
                                R.string.st_network_battery_unavailable
                        },
                    ),
                    value = stringResource(
                        when (battery.state) {
                            BatteryOptimizationState.Ignored -> R.string.st_status_ok
                            BatteryOptimizationState.Optimized -> R.string.st_status_fix
                            BatteryOptimizationState.Unsupported -> R.string.st_status_unavailable
                        },
                    ),
                    onClick = {
                        // Never flip local state: only the system dialog can
                        // change it, and the next resume reads the result.
                        val acted = if (battery.ignoring) {
                            BatteryOptimization.openSettings(context)
                        } else {
                            BatteryOptimization.requestIgnore(context)
                        }
                        if (!acted) {
                            Toast.makeText(
                                context,
                                resources.getString(R.string.st_network_battery_unsupported),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun dohLabel(provider: DohProviderId): String = stringResource(
    when (provider) {
        DohProviderId.CleanBrowsing -> R.string.st_network_doh_cleanbrowsing
        DohProviderId.OpenDns -> R.string.st_network_doh_opendns
        DohProviderId.NextDns -> R.string.st_network_doh_nextdns
        DohProviderId.Cloudflare -> R.string.st_network_doh_cloudflare
        DohProviderId.Google -> R.string.st_network_doh_google
        DohProviderId.AdGuard -> R.string.st_network_doh_adguard
        DohProviderId.Off -> R.string.st_network_doh_off
        DohProviderId.Custom -> R.string.st_network_doh_custom
    },
)

@Composable
private fun dohShortLabel(provider: DohProviderId): String = stringResource(
    when (provider) {
        DohProviderId.CleanBrowsing -> R.string.st_network_doh_short_cleanbrowsing
        DohProviderId.Cloudflare -> R.string.st_network_doh_short_cloudflare
        DohProviderId.Google -> R.string.st_network_doh_short_google
        else -> when (provider) {
            DohProviderId.OpenDns -> R.string.st_network_doh_opendns
            DohProviderId.NextDns -> R.string.st_network_doh_nextdns
            DohProviderId.AdGuard -> R.string.st_network_doh_adguard
            DohProviderId.Off -> R.string.st_network_doh_off
            else -> R.string.st_network_doh_custom
        }
    },
)

@Composable
private fun DohSettingsSection() {
    val s = AppSettings
    val extra = LocalMiruExtraColors.current
    val scheme = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    // Custom only becomes the active provider on Apply; the other choices
    // apply as soon as they are picked.
    var selected by remember(s.dohProvider) { mutableStateOf(s.dohProvider) }
    var draft by remember(s.dohCustomUrl) { mutableStateOf(s.dohCustomUrl) }
    var error by remember { mutableStateOf<String?>(null) }
    val invalidMessage = stringResource(R.string.st_network_doh_invalid)
    val applied = selected == DohProviderId.Custom &&
        s.dohProvider == DohProviderId.Custom &&
        draft.trim() == s.dohCustomUrl &&
        isValidDohUrl(draft) &&
        error == null

    SettingsSectionCard(
        title = stringResource(R.string.st_network_doh_title),
        description = stringResource(R.string.st_network_doh_desc),
        contentPadding = PaddingValues(0.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MiruSpace.L, vertical = MiruSpace.S)
                .defaultMinSize(minHeight = MiruSize.Row),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.st_network_doh_use),
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurface,
                )
                Text(
                    text = if (selected == DohProviderId.Custom) {
                        stringResource(R.string.st_network_doh_custom_subtitle)
                    } else if (selected == DohProviderId.Off) {
                        dohLabel(selected)
                    } else {
                        stringResource(R.string.st_network_doh_active_fmt, dohLabel(selected))
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = extra.accent,
                )
            }
            Box {
                val pillFilled = selected == DohProviderId.Custom
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MiruSpace.Xs),
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(
                            if (pillFilled) extra.accent else scheme.surfaceContainerLow,
                        )
                        .border(
                            MiruSize.Stroke,
                            when {
                                pillFilled -> extra.accent
                                expanded -> extra.accent
                                else -> scheme.outlineVariant
                            },
                            RoundedCornerShape(50),
                        )
                        .clickable(role = Role.Button) { expanded = true }
                        .heightIn(min = MiruSize.Control)
                        .padding(horizontal = MiruSpace.L, vertical = MiruSpace.S),
                ) {
                    Text(
                        text = dohShortLabel(selected),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (pillFilled) extra.onAccent else scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Icon(
                        imageVector = if (expanded) {
                            Icons.Filled.ExpandLess
                        } else {
                            Icons.Filled.ExpandMore
                        },
                        contentDescription = null,
                        tint = if (pillFilled) extra.onAccent else scheme.onSurface,
                        modifier = Modifier.size(MiruSize.Indicator),
                    )
                }
                DropdownMenu(
                    expanded = expanded,
                    onDismissRequest = { expanded = false },
                    containerColor = miruModalSurface(),
                    modifier = Modifier.width(256.dp),
                ) {
                    DohProviderId.entries.forEach { provider ->
                        if (provider == DohProviderId.Off || provider == DohProviderId.Custom) {
                            HorizontalDivider(
                                color = scheme.outlineVariant,
                                modifier = Modifier.padding(
                                    horizontal = MiruSpace.M,
                                    vertical = MiruSpace.Xs,
                                ),
                            )
                        }
                        val isSelected = provider == selected
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = dohLabel(provider),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailingIcon = if (isSelected) {
                                {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(MiruSize.Indicator),
                                    )
                                }
                            } else {
                                null
                            },
                            colors = MenuDefaults.itemColors(
                                textColor = if (isSelected) extra.onAccent else scheme.onSurface,
                                trailingIconColor = extra.onAccent,
                            ),
                            contentPadding = PaddingValues(
                                horizontal = MiruSpace.M,
                                vertical = MiruSpace.S,
                            ),
                            modifier = Modifier
                                .padding(horizontal = MiruSpace.Xs)
                                .clip(RoundedCornerShape(MiruRadius.BadgeLarge))
                                .background(
                                    if (isSelected) {
                                        extra.accent
                                    } else {
                                        androidx.compose.ui.graphics.Color.Transparent
                                    },
                                ),
                            onClick = {
                                expanded = false
                                selected = provider
                                error = null
                                if (provider != DohProviderId.Custom) {
                                    s.dohProvider = provider
                                }
                            },
                        )
                    }
                }
            }
        }
        if (selected == DohProviderId.Custom) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MiruSpace.L),
            ) {
                MiruTextField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        error = null
                    },
                    placeholder = stringResource(R.string.st_network_doh_custom_placeholder),
                    isError = error != null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.weight(1f),
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(extra.accent)
                        .clickable(role = Role.Button) {
                            val normalized = normalizeDohUrl(draft)
                            if (normalized == null) {
                                error = invalidMessage
                            } else {
                                draft = normalized
                                s.dohCustomUrl = normalized
                                s.dohProvider = DohProviderId.Custom
                                error = null
                            }
                        }
                        .heightIn(min = MiruSize.Control)
                        .padding(horizontal = MiruSpace.L, vertical = MiruSpace.S),
                ) {
                    Text(
                        text = stringResource(
                            if (applied) {
                                R.string.st_network_doh_applied
                            } else {
                                R.string.st_network_doh_apply
                            },
                        ),
                        style = MaterialTheme.typography.labelLarge,
                        color = extra.onAccent,
                        maxLines = 1,
                    )
                }
            }
            Text(
                text = error ?: stringResource(R.string.st_network_doh_custom_hint),
                style = MaterialTheme.typography.bodySmall,
                color = if (error != null) scheme.error else extra.muted,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = MiruSpace.L,
                        end = MiruSpace.L,
                        top = MiruSpace.S,
                        bottom = MiruSpace.M,
                    ),
            )
        }
    }
}

// Data: what the app keeps on the device, with a Clear button per bucket and
// a confirmation sheet (clearing the database drops everything that is not in
// the library, so it is the loudest one).
@Composable
fun DataSettingsScreen(contentPadding: PaddingValues) {
    val locale = LocalMiruLocale.current
    val context = LocalContext.current
    val storage = remember(context) {
        (context.applicationContext as ranarth.yomika.app.YomikaApp).storageUsageService
    }
    val scope = rememberCoroutineScope()
    var usage by remember { mutableStateOf(StorageUsage.Empty) }
    var loading by remember { mutableStateOf(true) }
    var confirm by remember { mutableStateOf<StorageBucket?>(null) }
    var cleaning by remember { mutableStateOf<StorageBucket?>(null) }
    var outOfLibraryConfirm by remember { mutableStateOf(false) }
    var purgingOutOfLibrary by remember { mutableStateOf(false) }

    LaunchedEffect(storage) {
        usage = runCatching { storage.refresh() }.getOrDefault(StorageUsage.Empty)
        loading = false
    }

    SettingsPage(contentPadding) {
        item(key = "storage") {
            SettingsSectionCard(
                title = stringResource(R.string.st_data_storage),
                description = stringResource(
                    R.string.st_data_total_fmt,
                    if (loading) stringResource(R.string.loading_value) else formatBytes(usage.totalBytes, locale),
                ),
                contentPadding = PaddingValues(0.dp),
            ) {
                val buckets = StorageBucket.entries.filter {
                    it != StorageBucket.MangaTranslations ||
                        ranarth.yomika.app.features.manga.MangaFeature.compiledIn()
                }
                buckets.forEachIndexed { index, bucket ->
                    if (index > 0) MiruRowDivider()
                    val size = usage.bytesFor(bucket)
                    val clearable = usage.isClearable(bucket)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = MiruSpace.L, end = MiruSpace.S)
                            .defaultMinSize(minHeight = MiruSize.Row),
                        horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(bucketTitle(bucket)),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (loading) {
                                    stringResource(R.string.loading_value)
                                } else {
                                    stringResource(R.string.st_data_size_fmt, formatBytes(size, locale))
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalMiruExtraColors.current.muted,
                            )
                        }
                        when {
                            loading -> CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = LocalMiruExtraColors.current.accent,
                                modifier = Modifier
                                    .padding(end = MiruSpace.M)
                                    .padding(MiruSpace.Xs)
                                    .size(MiruSize.Indicator),
                            )

                            cleaning == bucket -> CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = LocalMiruExtraColors.current.accent,
                                modifier = Modifier
                                    .padding(end = MiruSpace.M)
                                    .padding(MiruSpace.Xs)
                                    .size(MiruSize.Indicator),
                            )

                            size > 0L && !clearable -> Text(
                                text = stringResource(R.string.st_data_not_supported),
                                style = MaterialTheme.typography.bodySmall,
                                color = LocalMiruExtraColors.current.muted,
                                modifier = Modifier.padding(end = MiruSpace.M),
                            )

                            else -> Box(
                                modifier = Modifier
                                    .width(IntrinsicSize.Max)
                                    .padding(end = MiruSpace.Xs),
                            ) {
                                MiruCompactButton(
                                    label = stringResource(R.string.st_data_clear),
                                    ink = MaterialTheme.colorScheme.error,
                                    enabled = size > 0L && cleaning == null && !purgingOutOfLibrary,
                                    onClick = { confirm = bucket },
                                )
                            }
                        }
                    }
                }
                SettingsHint(stringResource(R.string.st_data_hint))
            }
        }
        item(key = "out-of-library") {
            SettingsSectionCard(
                title = stringResource(R.string.st_data_out_of_library),
                description = stringResource(R.string.st_data_out_of_library_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = MiruSpace.L, end = MiruSpace.S)
                        .defaultMinSize(minHeight = MiruSize.Row),
                    horizontalArrangement = Arrangement.spacedBy(MiruSpace.M),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (loading) {
                                stringResource(R.string.st_data_loading)
                            } else {
                                stringResource(
                                    R.string.st_data_out_of_library_count,
                                    usage.outOfLibraryBookCount,
                                    usage.orphanBookDirCount,
                                    formatBytes(usage.orphanBookBytes, locale),
                                )
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (purgingOutOfLibrary) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            color = LocalMiruExtraColors.current.accent,
                            modifier = Modifier
                                .padding(MiruSpace.Xs)
                                .size(MiruSize.Indicator),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .width(IntrinsicSize.Max)
                                .padding(end = MiruSpace.Xs),
                        ) {
                            MiruCompactButton(
                                label = stringResource(R.string.st_data_clear),
                                ink = MaterialTheme.colorScheme.error,
                                enabled = !loading &&
                                    cleaning == null &&
                                    !purgingOutOfLibrary &&
                                    (usage.outOfLibraryBookCount > 0 || usage.orphanBookDirCount > 0),
                                onClick = { outOfLibraryConfirm = true },
                            )
                        }
                    }
                }
            }
        }
    }

    confirm?.let { bucket ->
        AppBottomSheet(
            title = stringResource(bucketTitle(bucket)),
            description = stringResource(R.string.st_data_confirm_desc),
            onClose = { confirm = null },
            doneLabel = stringResource(R.string.st_data_clear),
            doneDanger = true,
            onDone = {
                confirm = null
                cleaning = bucket
                scope.launch {
                    runCatching { storage.clear(bucket) }
                    usage = runCatching { storage.refresh() }.getOrDefault(usage)
                    cleaning = null
                }
            },
        ) {
            Text(
                text = stringResource(bucketWarning(bucket)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }

    if (outOfLibraryConfirm) {
        AppBottomSheet(
            title = stringResource(R.string.st_data_out_of_library),
            description = stringResource(R.string.st_data_out_of_library_confirm_desc),
            onClose = { outOfLibraryConfirm = false },
            doneLabel = stringResource(R.string.st_data_clear),
            doneDanger = true,
            onDone = {
                outOfLibraryConfirm = false
                purgingOutOfLibrary = true
                scope.launch {
                    val result = runCatching { storage.purgeOutOfLibrary() }
                    if (result.isFailure) {
                        Toast.makeText(
                            context,
                            R.string.st_data_clear_failed,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    usage = runCatching { storage.refresh() }.getOrDefault(usage)
                    purgingOutOfLibrary = false
                }
            },
        ) {
            Text(
                text = stringResource(R.string.st_data_out_of_library_warning),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

private fun bucketTitle(bucket: StorageBucket): Int = when (bucket) {
    StorageBucket.Database -> R.string.st_data_database
    StorageBucket.Images -> R.string.st_data_images
    StorageBucket.NovelCache -> R.string.st_data_novels
    StorageBucket.MangaCache -> R.string.st_data_manga
    StorageBucket.MangaTranslations -> R.string.st_data_manga_translations
    StorageBucket.OfflineVideo -> R.string.st_data_video
}

private fun bucketWarning(bucket: StorageBucket): Int = when (bucket) {
    StorageBucket.Database -> R.string.st_data_database_warning
    StorageBucket.Images -> R.string.st_data_images_warning
    StorageBucket.NovelCache -> R.string.st_data_novels_warning
    StorageBucket.MangaCache -> R.string.st_data_manga_warning
    StorageBucket.MangaTranslations -> R.string.st_data_manga_translations_warning
    StorageBucket.OfflineVideo -> R.string.st_data_video_warning
}
