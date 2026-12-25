package ranarth.yomika.app.features.updates.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ranarth.yomika.app.BuildConfig
import ranarth.yomika.app.R
import ranarth.yomika.app.features.settings.ui.formatBytes
import ranarth.yomika.app.features.updates.data.AppUpdateResult
import ranarth.yomika.app.features.updates.data.appUpdateReleaseNotes
import ranarth.yomika.uikit.LocalMiruExtraColors
import ranarth.yomika.uikit.LocalMiruLocale
import ranarth.yomika.uikit.MiruButton
import ranarth.yomika.uikit.MiruButtonStyle
import ranarth.yomika.uikit.MiruRadius
import ranarth.yomika.uikit.MiruSize
import ranarth.yomika.uikit.MiruSpace
import ranarth.yomika.uikit.miruCardBorder
import ranarth.yomika.uikit.miruCardElevation
import ranarth.yomika.uikit.miruModalSurface

/**
 * Stitch update modal: app icon top-left, version badge top-right, title,
 * concise message, What's-new box, and exactly two side-by-side pill
 * actions (Cancel / Update). Colors follow the active Yomika theme.
 */
@Composable
fun AppUpdateDialog(
    update: AppUpdateResult.Available,
    onCancel: () -> Unit,
    onUpdate: () -> Unit,
) {
    val extra = LocalMiruExtraColors.current
    val locale = LocalMiruLocale.current
    val notes = appUpdateWhatsNew(update.body)
    // R.mipmap.ic_launcher is an adaptive-icon XML, which painterResource
    // cannot load (it only accepts vector/raster resources and crashes).
    // Rasterize the real launcher icon through PackageManager instead.
    val context = LocalContext.current
    val appIcon = remember(context) {
        runCatching {
            val drawable = context.packageManager.getApplicationIcon(context.packageName)
            val bitmap = Bitmap.createBitmap(192, 192, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, bitmap.width, bitmap.height)
            drawable.draw(Canvas(bitmap))
            bitmap.asImageBitmap()
        }.getOrNull()
    }
    Dialog(
        onDismissRequest = onCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = MiruSpace.Xl),
            shape = RoundedCornerShape(MiruRadius.Dialog),
            color = miruModalSurface(),
            shadowElevation = miruCardElevation(),
            border = miruCardBorder(),
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(MiruSpace.Xl),
                verticalArrangement = Arrangement.spacedBy(MiruSpace.L),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val iconModifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(MiruRadius.BadgeLarge))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(MiruRadius.BadgeLarge),
                        )
                    if (appIcon != null) {
                        Image(
                            bitmap = appIcon,
                            contentDescription = stringResource(R.string.header_app_icon),
                            contentScale = ContentScale.Crop,
                            modifier = iconModifier,
                        )
                    } else {
                        Box(iconModifier.background(extra.accent.copy(alpha = 0.14f)))
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(extra.accent.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(extra.accent),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (update.sizeBytes != null) {
                                update.version + " · " + formatBytes(update.sizeBytes, locale)
                            } else {
                                update.version
                            },
                            style = MaterialTheme.typography.labelMedium
                                .copy(fontWeight = FontWeight.SemiBold),
                            color = extra.accent,
                            maxLines = 1,
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(MiruSpace.S)) {
                    Text(
                        text = stringResource(R.string.st_updates_modal_title),
                        style = MaterialTheme.typography.titleLarge
                            .copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(
                            R.string.st_updates_modal_message_fmt,
                            update.version,
                            BuildConfig.VERSION_NAME,
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = extra.muted,
                    )
                    if (notes.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(MiruRadius.Inner))
                                .background(extra.accent.copy(alpha = 0.08f))
                                .border(
                                    width = 1.dp,
                                    color = MaterialTheme.colorScheme.outlineVariant,
                                    shape = RoundedCornerShape(MiruRadius.Inner),
                                )
                                .padding(horizontal = 14.dp, vertical = MiruSpace.M),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.st_updates_modal_whats_new),
                                style = MaterialTheme.typography.labelSmall
                                    .copy(fontWeight = FontWeight.Bold),
                                color = extra.accent,
                            )
                            notes.forEach { line ->
                                Row(verticalAlignment = Alignment.Top) {
                                    Box(
                                        Modifier
                                            .padding(top = 7.dp)
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(extra.accent.copy(alpha = 0.65f)),
                                    )
                                    Spacer(Modifier.width(9.dp))
                                    Text(
                                        text = line,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Equal halves at the primary height: Secondary's own
                    // minimum is shorter, which made Cancel look smaller.
                    MiruButton(
                        onClick = onCancel,
                        style = MiruButtonStyle.Secondary,
                        modifier = Modifier.weight(1f).height(MiruSize.ButtonPrimary),
                    ) {
                        Text(stringResource(R.string.st_cancel))
                    }
                    MiruButton(
                        onClick = onUpdate,
                        style = MiruButtonStyle.Primary,
                        modifier = Modifier.weight(1f).height(MiruSize.ButtonPrimary),
                    ) {
                        Text(stringResource(R.string.st_updates_modal_update))
                    }
                }
            }
        }
    }
}

/** Up to three concise release-note lines for the What's-new box. */
internal fun appUpdateWhatsNew(body: String?): List<String> =
    appUpdateReleaseNotes(body)
        .lineSequence()
        .map { it.trim() }
        .filter { line ->
            line.length > 3 &&
                !line.startsWith("Yomika v", ignoreCase = true) &&
                !line.startsWith("Changes since", ignoreCase = true) &&
                !line.contains("changelog is generated", ignoreCase = true) &&
                !line.contains("Back up the library", ignoreCase = true) &&
                line.lowercase() !in setOf(
                    "what's new", "new", "added", "changed", "fixed", "changelog",
                )
        }
        .map { if (it.length > 120) it.take(117).trimEnd() + "…" else it }
        .take(3)
        .toList()
