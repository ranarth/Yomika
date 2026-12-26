package ranarth.yomika.uikit

import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale

/**
 * THE switch. Material's default off state uses the theme outline, which is
 * white on the light glass themes and disappears on a light modal. The muted
 * ink keeps thumb, track and border visible on every palette; on keeps the
 * theme accent. Stitch switches are slimmer than Material's 52x32.
 */
@Composable
fun MiruSwitch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val extra = LocalMiruExtraColors.current
    Switch(
        modifier = modifier.scale(0.82f),
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = extra.onAccent,
            checkedTrackColor = extra.accent,
            checkedBorderColor = extra.accent,
            checkedIconColor = extra.onAccent,
            uncheckedThumbColor = extra.muted,
            uncheckedTrackColor = extra.muted.copy(alpha = 0.32f),
            uncheckedBorderColor = extra.muted.copy(alpha = 0.55f),
            uncheckedIconColor = extra.muted,
            disabledCheckedThumbColor = extra.onAccent.copy(alpha = 0.70f),
            disabledCheckedTrackColor = extra.accent.copy(alpha = 0.40f),
            disabledCheckedBorderColor = extra.accent.copy(alpha = 0.40f),
            disabledCheckedIconColor = extra.onAccent.copy(alpha = 0.50f),
            disabledUncheckedThumbColor = extra.muted.copy(alpha = 0.60f),
            disabledUncheckedTrackColor = extra.muted.copy(alpha = 0.22f),
            disabledUncheckedBorderColor = extra.muted.copy(alpha = 0.40f),
        ),
    )
}
