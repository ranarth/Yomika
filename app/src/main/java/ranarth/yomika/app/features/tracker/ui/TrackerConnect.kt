package ranarth.yomika.app.features.tracker.ui

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import ranarth.yomika.app.R
import ranarth.yomika.app.features.tracker.data.TrackerAuthKind
import ranarth.yomika.app.features.tracker.data.TrackerClients
import ranarth.yomika.app.features.tracker.data.TrackerService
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

/**
 * Connect flow per auth kind, Stitch card style:
 * - BrowserOAuth with no client config yet: register-app link, redirect
 *   URI to register, paste client id (+ secret), then open the browser.
 * - Password: username/password exchanged once for a token.
 * - PersonalToken: paste the token created in the service settings.
 */
@Composable
fun TrackerConnectDialog(
    service: TrackerService,
    onDismiss: () -> Unit,
    onConnected: () -> Unit = onDismiss,
) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val extra = LocalMiruExtraColors.current
    val client = TrackerClients.client(service)

    // Prefill a built-in/pasted client id (e.g. Bangumi) so the user
    // only has to paste the client secret when one is still missing.
    var clientId by remember { mutableStateOf(TrackerStore.clientIdFor(service)) }
    var clientSecret by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    val needsSetup = service.authKind == TrackerAuthKind.BrowserOAuth &&
        service.needsClientId && !TrackerStore.hasClientConfig(service)

    fun openBrowserLogin() {
        val url = client?.beginLogin()
        if (url == null) {
            error = resources.getString(R.string.trk_client_missing)
        } else {
            context.openTrackerLoginInBrowser(url)
            onDismiss()
        }
    }

    fun submit() {
        error = ""
        when (service.authKind) {
            TrackerAuthKind.BrowserOAuth -> {
                if (needsSetup) {
                    TrackerStore.saveClientConfig(service, clientId, clientSecret)
                }
                openBrowserLogin()
            }
            TrackerAuthKind.Password -> {
                busy = true
                scope.launch {
                    runCatching {
                        client?.loginWithPassword(username.trim(), password)
                            ?: error("unsupported")
                    }.onSuccess { onConnected() }
                        .onFailure { error = it.message.orEmpty() }
                    password = ""
                    busy = false
                }
            }
            TrackerAuthKind.PersonalToken -> {
                busy = true
                scope.launch {
                    runCatching {
                        client?.loginWithToken(token.trim()) ?: error("unsupported")
                    }.onSuccess { onConnected() }
                        .onFailure { error = it.message.orEmpty() }
                    busy = false
                }
            }
        }
    }

    val canSubmit = !busy && when (service.authKind) {
        TrackerAuthKind.BrowserOAuth -> !needsSetup ||
            (clientId.isNotBlank() &&
                (!service.needsClientSecret || clientSecret.isNotBlank()))
        TrackerAuthKind.Password -> username.isNotBlank() && password.isNotBlank()
        TrackerAuthKind.PersonalToken -> token.isNotBlank()
    }

    Dialog(
        onDismissRequest = onDismiss,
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
                modifier = Modifier.padding(MiruSpace.L),
                verticalArrangement = Arrangement.spacedBy(MiruSpace.M),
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    ServiceBadge(service)
                    Text(
                        stringResource(R.string.trk_login_service, service.displayName),
                        style = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClick = onDismiss),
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

                when (service.authKind) {
                    TrackerAuthKind.BrowserOAuth -> {
                        if (needsSetup) {
                            Text(
                                stringResource(
                                    R.string.trk_client_setup,
                                    service.displayName,
                                    if (service.needsClientSecret) {
                                        stringResource(R.string.trk_client_and_secret)
                                    } else {
                                        ""
                                    },
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = extra.muted,
                            )
                            Text(
                                stringResource(
                                    R.string.trk_redirect_uri, service.redirectUri,
                                ),
                                style = MaterialTheme.typography.bodySmall
                                    .copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            if (service.registrationUrl.isNotBlank()) {
                                MiruButton(
                                    onClick = {
                                        context.startActivity(
                                            Intent(
                                                Intent.ACTION_VIEW,
                                                Uri.parse(service.registrationUrl),
                                            ),
                                        )
                                    },
                                    style = MiruButtonStyle.Secondary,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text(stringResource(R.string.trk_register_app)) }
                            }
                            MiruTextField(
                                value = clientId,
                                onValueChange = { clientId = it },
                                label = stringResource(R.string.trk_client_id),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            if (service.needsClientSecret) {
                                MiruTextField(
                                    value = clientSecret,
                                    onValueChange = { clientSecret = it },
                                    label = stringResource(R.string.trk_client_secret),
                                    visualTransformation = PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                    TrackerAuthKind.Password -> {
                        MiruTextField(
                            value = username,
                            onValueChange = { username = it },
                            label = stringResource(R.string.trk_username),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        MiruTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = stringResource(R.string.trk_password),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    TrackerAuthKind.PersonalToken -> {
                        Text(
                            stringResource(R.string.trk_token_hint, service.displayName),
                            style = MaterialTheme.typography.bodySmall,
                            color = extra.muted,
                        )
                        if (service.registrationUrl.isNotBlank()) {
                            MiruButton(
                                onClick = {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse(service.registrationUrl),
                                        ),
                                    )
                                },
                                style = MiruButtonStyle.Secondary,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text(stringResource(R.string.trk_register_app)) }
                        }
                        MiruTextField(
                            value = token,
                            onValueChange = { token = it },
                            label = stringResource(R.string.trk_token),
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (error.isNotBlank()) {
                    Text(
                        error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    MiruButton(
                        onClick = onDismiss,
                        style = MiruButtonStyle.Secondary,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.st_cancel)) }
                    MiruButton(
                        onClick = ::submit,
                        style = MiruButtonStyle.Primary,
                        enabled = canSubmit,
                        modifier = Modifier.weight(1f),
                    ) {
                        if (busy) {
                            CircularProgressIndicator(Modifier.size(16.dp))
                        } else {
                            Text(
                                stringResource(
                                    if (needsSetup) {
                                        R.string.trk_save_continue
                                    } else {
                                        R.string.trk_login
                                    },
                                ),
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Mihon's tracker login opening (Context.openInBrowser with
 * forceDefaultBrowser = true): a plain ACTION_VIEW, but pinned to the
 * default browser's package so verified app links / in-app handlers
 * cannot intercept the authorize page. Not a Custom Tab.
 */
internal fun Context.openTrackerLoginInBrowser(url: String) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
        defaultBrowserPackageName()?.let { setPackage(it) }
    }
    startActivity(intent)
}

private fun Context.defaultBrowserPackageName(): String? {
    val browserIntent = Intent(Intent.ACTION_VIEW, Uri.parse("http://"))
    val resolveInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        packageManager.resolveActivity(
            browserIntent,
            PackageManager.ResolveInfoFlags.of(
                PackageManager.MATCH_DEFAULT_ONLY.toLong(),
            ),
        )
    } else {
        @Suppress("DEPRECATION")
        packageManager.resolveActivity(
            browserIntent,
            PackageManager.MATCH_DEFAULT_ONLY,
        )
    }
    return resolveInfo?.activityInfo?.packageName
}
