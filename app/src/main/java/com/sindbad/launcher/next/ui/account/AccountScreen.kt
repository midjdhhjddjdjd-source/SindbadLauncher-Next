package com.sindbad.launcher.next.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.data.AccountStore
import com.sindbad.launcher.next.data.AccountToken
import com.sindbad.launcher.next.data.AuthConfig
import com.sindbad.launcher.next.data.MicrosoftAuth
import com.sindbad.launcher.next.ui.components.Panel
import com.sindbad.launcher.next.ui.components.ScreenHeader
import com.sindbad.launcher.next.ui.components.ltrNumber
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The account screen: signed out, waiting for a code, or signed in.
 *
 * The copy here is the one place in the app where a wrong sentence costs a person
 * their account, so every line says what will happen before it happens: that the
 * password is typed at Microsoft and not here, that the code expires, that the
 * token stays on this phone, and that signing out removes it from this phone and
 * nowhere else.
 */
@Composable
fun AccountScreen(
    onBack: () -> Unit,
) {
    val appContext = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { AccountStore(appContext) }

    var token by remember { mutableStateOf<AccountToken?>(null) }
    var code by remember { mutableStateOf<MicrosoftAuth.DeviceCode?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var pollJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        token = withContext(Dispatchers.IO) { store.load() }
    }

    fun startSignIn() {
        if (!AuthConfig.isConfigured) {
            // A person should never be shown the app's own configuration. The
            // sentence exists for a log, where a developer will look.
            android.util.Log.w("SindbadAccount", appContext.getString(R.string.account_no_client_id))
            return
        }
        // Asking for a new code replaces the old poll rather than running beside it.
        pollJob?.cancel()
        busy = true
        message = null
        pollJob = scope.launch {
            val auth = MicrosoftAuth(AuthConfig.CLIENT_ID)
            when (val started = withContext(Dispatchers.IO) { auth.requestDeviceCode() }) {
                is MicrosoftAuth.Result.ShowCode -> {
                    code = started.code
                    busy = false
                    // Poll on the interval Microsoft gave, and back off when it asks.
                    var interval = started.code.intervalSeconds.toLong()
                    var waited = 0L
                    while (waited < started.code.expiresInSeconds) {
                        delay(interval * 1000L)
                        waited += interval
                        when (val polled = withContext(Dispatchers.IO) { auth.pollForToken(started.code) }) {
                            is MicrosoftAuth.Result.SignedIn -> {
                                withContext(Dispatchers.IO) { store.save(polled.token) }
                                token = polled.token
                                code = null
                                message = null
                                return@launch
                            }
                            MicrosoftAuth.Result.Pending -> Unit
                            MicrosoftAuth.Result.SlowDown -> interval += 5
                            is MicrosoftAuth.Result.Expired -> {
                                code = null
                                message = polled.message
                                return@launch
                            }
                            is MicrosoftAuth.Result.Refused -> {
                                code = null
                                message = refusalText(appContext, polled)
                                return@launch
                            }
                            is MicrosoftAuth.Result.Failed -> {
                                code = null
                                message = polled.message
                                return@launch
                            }
                            is MicrosoftAuth.Result.ShowCode -> Unit
                        }
                    }
                    code = null
                    message = appContext.getString(R.string.account_code_expired)
                }
                is MicrosoftAuth.Result.Failed -> {
                    busy = false
                    message = started.message
                }
                else -> {
                    busy = false
                    message = appContext.getString(R.string.account_start_failed)
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.account_title), onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = SindbadDimens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(SindbadDimens.Gap),
        ) {
            val signedIn = token
            val shownCode = code
            when {
                signedIn != null -> Panel {
                    Text(
                        text = stringResource(R.string.account_signed_in_as),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = signedIn.username,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.account_stored_here),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            store.clear()
                            token = null
                            message = null
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = SindbadDimens.TouchTarget),
                    ) {
                        Text(stringResource(R.string.account_sign_out))
                    }
                    Text(
                        text = stringResource(R.string.account_sign_out_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                shownCode != null -> Panel {
                    Text(
                        text = stringResource(R.string.account_code_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.account_code_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = ltrNumber(shownCode.userCode),
                        style = MaterialTheme.typography.displaySmall,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = ltrNumber(shownCode.verificationUri),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.account_code_waiting),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    // A code dies after about fifteen minutes, and a screen that
                    // waits without saying so is waiting for nothing.
                    Text(
                        text = stringResource(
                            R.string.account_code_lifetime,
                            ltrNumber("${shownCode.expiresInSeconds / 60}"),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = { startSignIn() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = SindbadDimens.TouchTarget),
                    ) {
                        Text(stringResource(R.string.account_code_new))
                    }
                }

                !AuthConfig.isConfigured -> Panel {
                    Text(
                        text = stringResource(R.string.account_unavailable_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.account_unavailable_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                else -> Panel {
                    Text(
                        text = stringResource(R.string.account_signed_out_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.account_signed_out_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Button(
                        enabled = !busy,
                        onClick = { startSignIn() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = SindbadDimens.TouchTarget),
                    ) {
                        Text(stringResource(R.string.account_sign_in))
                    }
                    Text(
                        text = stringResource(R.string.account_password_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            message?.let { text ->
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

/** A refusal, said in a way a person can act on rather than as a code. */
private fun refusalText(
    context: android.content.Context,
    refused: MicrosoftAuth.Result.Refused,
): String = when (refused.reason) {
    MicrosoftAuth.Reason.NoXboxAccount -> context.getString(R.string.account_no_xbox)
    MicrosoftAuth.Reason.ChildAccount -> context.getString(R.string.account_child)
    MicrosoftAuth.Reason.Banned -> context.getString(R.string.account_banned)
    MicrosoftAuth.Reason.NoGame -> context.getString(R.string.account_no_game)
    MicrosoftAuth.Reason.Network -> context.getString(R.string.account_network)
    MicrosoftAuth.Reason.Unexpected -> refused.detail
}
