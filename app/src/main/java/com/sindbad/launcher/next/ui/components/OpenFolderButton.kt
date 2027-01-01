package com.sindbad.launcher.next.ui.components

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.core.content.FileProvider
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.ui.theme.SindbadDimens
import java.io.File

/**
 * Opens a folder of the app's own files in whatever the device uses for folders.
 *
 * Without this there is no way to put a mod or a world into an instance without
 * a computer and a cable, and every guide written for this launcher would have
 * to start there. The folder is handed over as a content URI with read and write
 * granted to the viewer, not as a path: a path is meaningless to another app on
 * a modern Android.
 *
 * Not every device has an app that opens a directory, which is why the failure
 * is a sentence and the path rather than a crash.
 */
@Composable
fun OpenFolderButton(context: Context, path: String) {
    var failed by remember(path) { mutableStateOf(false) }
    val folder = remember(path) { File(path) }

    OutlinedButton(
        onClick = {
            val authority = context.packageName + ".fileprovider"
            val uri = runCatching {
                FileProvider.getUriForFile(context, authority, folder)
            }.getOrNull() ?: run { failed = true; return@OutlinedButton }
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
            try {
                context.startActivity(Intent.createChooser(intent, null))
                failed = false
            } catch (error: ActivityNotFoundException) {
                failed = true
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = SindbadDimens.TouchTarget),
    ) {
        Text(
            text = stringResource(R.string.instance_folder_open),
            style = MaterialTheme.typography.labelLarge,
        )
    }

    if (failed) {
        Text(
            text = stringResource(R.string.instance_folder_no_app),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
