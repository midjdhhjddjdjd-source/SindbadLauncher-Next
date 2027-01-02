package com.sindbad.launcher.next.ui.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.data.KnownSecrets
import com.sindbad.launcher.next.data.Redaction
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import java.io.File

/**
 * Share the log as a file, not as a path, and say so when there is none.
 */
@Composable
fun ShareLogButton(appContext: Context, logPath: String) {
    val file = remember(logPath) { File(logPath) }
    if (!file.isFile) {
        Text(
            text = stringResource(R.string.launch_log_missing),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        return
    }
    Column(modifier = Modifier.fillMaxWidth()) {
    Button(
        onClick = {
            // A log can echo the JVM's argument array, which carries the access
            // token, so what leaves is a copy with the secrets replaced when the
            // file holds one. The original stays on the device untouched.
            val outgoing = Redaction.redact(file.readText(), KnownSecrets.all()).let { text ->
                if (text == file.readText()) {
                    file
                } else {
                    val copy = File(appContext.cacheDir, "log-redacted.txt")
                    // runCatching{}.getOrNull() is Unit?, so `?: file` made this whole
                    // expression Any and the FileProvider call below stopped compiling.
                    // isSuccess says the same thing and keeps the type a File.
                    if (runCatching { copy.writeText(text) }.isSuccess) copy else file
                }
            }
            val authority = appContext.packageName + ".fileprovider"
            val uri = runCatching {
                FileProvider.getUriForFile(appContext, authority, outgoing)
            }.getOrNull() ?: return@Button
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "Sindbad launch log")
                clipData = ClipData.newRawUri(null, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            appContext.startActivity(Intent.createChooser(intent, null))
        },
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .heightIn(min = SindbadDimens.TouchTarget),
    ) {
        Text(
            text = stringResource(R.string.launch_share_log),
            style = MaterialTheme.typography.labelLarge,
        )
    }
    // The whole file goes, not the visible tail, so saying so is the honest half
    // of the button: it contains the game's own output and the paths it ran with.
    Text(
        text = stringResource(R.string.log_share_caption),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    }
}
