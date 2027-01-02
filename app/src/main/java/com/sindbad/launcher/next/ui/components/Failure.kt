package com.sindbad.launcher.next.ui.components

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sindbad.launcher.next.BuildConfig
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.data.KnownSecrets
import com.sindbad.launcher.next.data.Redaction
import com.sindbad.launcher.next.ui.theme.SindbadDimens

/**
 * Who a failure belongs to, in one sentence.
 *
 * The launch card learned this first: a person reading a failure needs to know
 * whether they can do anything about it before they read the details. Every error
 * surface in the app says it in the same words.
 */
enum class Blame {
    /** A gap or a bug in this build. */
    App,

    /** Something about this device or this instance's setup. */
    Setup,

    /** The network or the server at the other end. */
    Connection,

    /** A download that did not arrive intact. */
    Download,
}

/**
 * A failure, shown the way the launch outcome card shows one: a title, a sentence
 * saying whose problem it is, the specific message, and a share that carries the
 * build and device facts, so one paste is enough for someone else to act on.
 */
@Composable
fun FailureCard(
    context: Context,
    title: String,
    blame: Blame,
    message: String,
    report: String,
    retryText: String? = null,
    onRetry: (() -> Unit)? = null,
) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Text(
                text = stringResource(
                    when (blame) {
                        Blame.App -> R.string.failure_blame_app
                        Blame.Setup -> R.string.failure_blame_setup
                        Blame.Connection -> R.string.failure_blame_connection
                        Blame.Download -> R.string.failure_blame_download
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(
                    when (blame) {
                        Blame.App -> R.string.failure_next_app
                        Blame.Setup -> R.string.failure_next_setup
                        Blame.Connection -> R.string.failure_next_connection
                        Blame.Download -> R.string.failure_next_download
                    },
                ),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            ShareErrorButton(context, report)
            if (retryText != null && onRetry != null) {
                OutlinedButton(
                    onClick = onRetry,
                    modifier = Modifier.heightIn(min = SindbadDimens.TouchTarget),
                ) {
                    Text(retryText, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/**
 * Share the failure as text.
 *
 * A failure that never produced a log still has to be sendable, so the card's own
 * facts are what a person hands over.
 */
@Composable
fun ShareErrorButton(context: Context, report: String) {
    val subject = stringResource(R.string.failure_share_subject)
    Column(modifier = Modifier.fillMaxWidth()) {
        Button(
            onClick = {
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_SUBJECT, subject)
                    putExtra(Intent.EXTRA_TEXT, report)
                }
                context.startActivity(Intent.createChooser(intent, null))
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
                .heightIn(min = SindbadDimens.TouchTarget),
        ) {
            Text(
                text = stringResource(R.string.launch_share_error),
                style = MaterialTheme.typography.labelLarge,
            )
        }
        // A person deciding whether to send this needs to know what leaves the
        // phone. It is the text above, the app's version, the Android version and
        // the device model: no more, and saying so is the difference between a
        // button someone presses and one they are afraid of.
        Text(
            text = stringResource(R.string.failure_share_caption),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * The diagnostic block a share carries: the build, the device, where it happened,
 * and what happened. Field names stay in English because they are keys rather
 * than prose, and the values are whatever the device says.
 */
fun diagnosticReport(
    context: Context,
    area: String,
    headline: String,
    message: String,
    extra: String? = null,
    warnings: List<String> = emptyList(),
): String = Redaction.redact(secrets = KnownSecrets.all()) { rawReport(context, area, headline, message, extra, warnings) }

private fun rawReport(
    context: Context,
    area: String,
    headline: String,
    message: String,
    extra: String?,
    warnings: List<String>,
): String = buildString {
    appendLine("Sindbad Launcher " + BuildConfig.VERSION_NAME + " (pack: " + BuildConfig.PACK_MODE + ")")
    appendLine("Android " + Build.VERSION.RELEASE + " (SDK " + Build.VERSION.SDK_INT + ")")
    appendLine(
        "Device: " + Build.MANUFACTURER + " " + Build.MODEL + " " +
            (Build.SUPPORTED_ABIS.firstOrNull() ?: "unknown abi"),
    )
    appendLine("Where: " + area)
    appendLine("What: " + headline)
    message.takeIf { it.isNotBlank() }?.let { appendLine("Detail: " + it) }
    extra?.takeIf { it.isNotBlank() }?.let { appendLine(it) }
    if (warnings.isNotEmpty()) {
        appendLine("Warnings (" + warnings.size + "):")
        warnings.forEach { appendLine("  " + it) }
    }
}
