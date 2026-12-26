package ranarth.yomika.uikit

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp

// One visual frame for every text field: 40dp row, theme radius, filled plate,
// 1dp idle border and 2dp accent/error border. Sits inside MiruTextField and
// MiruSearchDecoration; screens never build their own field chrome.
@Composable
internal fun MiruFieldFrame(
    modifier: Modifier = Modifier,
    minHeight: Dp = MiruSize.Control,
    focused: Boolean = false,
    enabled: Boolean = true,
    isError: Boolean = false,
    plate: Boolean = true,
    pill: Boolean = false,
    content: @Composable RowScope.() -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val extra = LocalMiruExtraColors.current
    // Stitch input boxes: generously rounded on every side, not the old
    // slim near-rectangle.
    val shape = if (pill) RoundedCornerShape(50) else RoundedCornerShape(MiruRadius.Xl)
    val stroke = if (isError || focused) MiruSize.StrokeFocus else MiruSize.Stroke
    // Idle border/fill must read against the host surface: on the light
    // glass themes outlineVariant and the card surface are both white, so a
    // field on a white modal vanished. Muted ink border + the tinted
    // surfaceVariant fill stay visible in light, dark and glass.
    val borderColor = when {
        isError -> scheme.error
        focused && enabled -> extra.accent
        enabled -> extra.muted.copy(alpha = 0.60f)
        else -> extra.muted.copy(alpha = 0.35f)
    }
    val fill = when {
        !plate -> Color.Transparent
        enabled -> scheme.surfaceVariant
        else -> scheme.surfaceVariant.copy(alpha = 0.45f)
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .background(fill, shape)
            .border(stroke, borderColor, shape),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}
