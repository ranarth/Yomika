package ranarth.yomika.uikit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/**
 * Centered counterpart to [AppBottomSheet] for short decisions and forms:
 * the same modal surface, title/description header, close affordance and
 * Cancel/Done pill actions, but floating in the middle of the screen
 * instead of rising from the bottom edge.
 */
@Composable
fun AppCenteredDialog(
    title: String,
    description: String,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    closeLabel: String? = null,
    doneLabel: String? = null,
    onDone: (() -> Unit)? = null,
    doneEnabled: Boolean = true,
    doneDanger: Boolean = false,
    // Stitch selection dialogs keep Cancel/APPLY as intrinsic pills at the
    // end of the row; confirms keep the equal halves of the sheet footer.
    actionsAtEnd: Boolean = false,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val extra = LocalMiruExtraColors.current
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .padding(horizontal = MiruSpace.L),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                modifier = modifier
                    .widthIn(max = MiruSize.ContentMaxWidth)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(MiruRadius.Dialog),
                color = miruModalSurface(),
                // Pin the ink like AppBottomSheet: the glass modal surface is
                // not a scheme role, so colourless text would fall back to black.
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = miruCardElevation(),
                border = miruCardBorder(),
                tonalElevation = 0.dp,
            ) {
                Column(modifier = Modifier.padding(MiruSpace.L)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleLarge
                                .copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onClose),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = closeLabel
                                    ?: stringResource(R.string.lib_close),
                                tint = extra.muted,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    if (description.isNotBlank()) {
                        Spacer(Modifier.height(MiruSpace.Xs))
                        Text(
                            text = description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = extra.muted,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 480.dp)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        content()
                    }
                    Spacer(Modifier.height(MiruSpace.L))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (actionsAtEnd) {
                            Arrangement.spacedBy(MiruSpace.S, Alignment.End)
                        } else {
                            Arrangement.spacedBy(MiruSpace.S)
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val actionModifier = if (actionsAtEnd) {
                            Modifier
                        } else {
                            Modifier.weight(1f)
                        }
                        MiruButton(
                            onClick = onClose,
                            modifier = actionModifier,
                            style = MiruButtonStyle.Secondary,
                        ) {
                            Text(text = closeLabel ?: stringResource(R.string.lib_close))
                        }
                        if (doneLabel != null && onDone != null) {
                            MiruButton(
                                onClick = onDone,
                                enabled = doneEnabled,
                                modifier = actionModifier,
                                style = if (doneDanger) {
                                    MiruButtonStyle.Destructive
                                } else {
                                    MiruButtonStyle.Primary
                                },
                            ) {
                                Text(text = doneLabel)
                            }
                        }
                    }
                }
            }
        }
    }
}
