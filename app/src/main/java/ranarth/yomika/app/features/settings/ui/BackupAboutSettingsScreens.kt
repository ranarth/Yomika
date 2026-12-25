package ranarth.yomika.app.features.settings.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import ranarth.yomika.app.BuildConfig
import ranarth.yomika.app.R
import ranarth.yomika.core.log.LogExporter
import ranarth.yomika.core.log.MiruFileLogger
import ranarth.yomika.core.log.MiruLog
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.MiruActionRow
import ranarth.yomika.uikit.MiruRowDivider
import ranarth.yomika.uikit.SettingsPage
import ranarth.yomika.app.features.updates.data.AppRelease
import ranarth.yomika.app.features.updates.data.AppUpdateResult
import ranarth.yomika.app.features.updates.ui.AppUpdateDialog
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val LOG_FILE_TIMESTAMP: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault())

// About + support: version (tap copies it), the repository, a bug report
// shortcut and the log export used for troubleshooting.
@Composable
fun AboutSettingsScreen(contentPadding: PaddingValues) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val clipboard = LocalClipboardManager.current
    val version = remember {
        val name = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "dev"
        val hash = runCatching { BuildConfig.GIT_COMMIT }.getOrDefault("dev")
        "$name · ${BuildConfig.BUILD_TYPE} · $hash"
    }
    fun open(url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            // Settings can be hosted by a non-Activity context, where Android
            // rejects startActivity without this flag.
            if (context !is android.app.Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(intent) }.onFailure { e ->
            MiruLog.w("settings", "event=about_link_failed host=${Uri.parse(url).host}", e)
        }
    }
    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
    val scope = rememberCoroutineScope()
    var exportingLogs by remember { mutableStateOf(false) }
    var previewingUpdate by remember { mutableStateOf(false) }
    val exportLogs = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            exportingLogs = true
            val written = try {
                withContext(Dispatchers.IO) {
                    MiruFileLogger.flush()
                    runCatching {
                        val dir = MiruFileLogger.currentDirectory()
                            ?: return@runCatching 0L
                        val output = context.contentResolver.openOutputStream(uri)
                            ?: error("Cannot open the selected file")
                        output.use { LogExporter.write(dir, it) }
                    }
                }
            } finally {
                exportingLogs = false
            }
            when {
                written.isFailure -> toast(resources.getString(R.string.st_support_logs_failed))
                (written.getOrNull() ?: 0L) <= 0L ->
                    toast(resources.getString(R.string.st_support_logs_empty))
                else -> toast(resources.getString(R.string.st_support_logs_exported))
            }
        }
    }

    SettingsPage(contentPadding) {
        item(key = "about") {
            SettingsSectionCard(
                title = stringResource(R.string.st_about),
                description = stringResource(R.string.st_about_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                MiruActionRow(
                    icon = Icons.Filled.Info,
                    title = stringResource(R.string.st_about_version),
                    subtitle = version,
                    onClick = {
                        clipboard.setText(AnnotatedString(version))
                        Toast.makeText(
                            context,
                            resources.getString(R.string.st_copied),
                            Toast.LENGTH_SHORT,
                        ).show()
                    },
                )
                MiruRowDivider()
                MiruActionRow(
                    icon = Icons.Filled.Code,
                    title = stringResource(R.string.st_about_repo),
                    subtitle = AppRelease.RepoUrl.removePrefix("https://"),
                    onClick = { open(AppRelease.RepoUrl) },
                )
                MiruRowDivider()
                MiruActionRow(
                    icon = Icons.Filled.BugReport,
                    title = stringResource(R.string.st_about_report),
                    subtitle = stringResource(R.string.st_about_report_desc),
                    onClick = { open(AppRelease.NewIssueUrl) },
                )
                MiruRowDivider()
                MiruActionRow(
                    icon = Icons.Filled.Refresh,
                    title = stringResource(R.string.st_about_preview_update),
                    subtitle = stringResource(R.string.st_about_preview_update_desc),
                    onClick = { previewingUpdate = true },
                )
            }
        }
        item(key = "support") {
            SettingsSectionCard(
                title = stringResource(R.string.st_support),
                description = stringResource(R.string.st_support_desc),
                contentPadding = PaddingValues(0.dp),
            ) {
                MiruActionRow(
                    icon = Icons.Filled.Description,
                    title = stringResource(R.string.st_support_logs),
                    subtitle = if (exportingLogs) {
                        stringResource(R.string.loading_exporting)
                    } else {
                        stringResource(R.string.st_support_logs_desc)
                    },
                    enabled = !exportingLogs,
                    trailing = if (exportingLogs) {
                        {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = LocalMiruExtraColors.current.accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        val dir = MiruFileLogger.currentDirectory()
                        if (dir == null || LogExporter.files(dir).isEmpty()) {
                            toast(resources.getString(R.string.st_support_logs_empty))
                        } else {
                            exportLogs.launch(
                                "yomika-logs-" + LOG_FILE_TIMESTAMP.format(Instant.now()) + ".txt",
                            )
                        }
                    },
                )
            }
        }
    }
    if (previewingUpdate) {
        // Visual preview only: sample data, and Update just closes instead
        // of opening a release, so it is safe to tap while testing.
        AppUpdateDialog(
            update = AppUpdateResult.Available(
                version = "v9.9.9 (preview)",
                url = AppRelease.ReleasesUrl,
                name = "Preview",
                body = resources.getString(R.string.st_about_preview_update_notes),
                sizeBytes = 66_700_000L,
            ),
            onCancel = { previewingUpdate = false },
            onUpdate = { previewingUpdate = false },
        )
    }
}
