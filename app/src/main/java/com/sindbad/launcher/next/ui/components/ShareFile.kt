package com.sindbad.launcher.next.ui.components

import android.content.ClipData
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * Hands one file to another app: a screenshot, a log, a crash report.
 *
 * A path means nothing to another app on a modern Android, so the file goes over
 * as a content URI with a one-shot read grant, and the chooser is what makes the
 * grant reach the app the person picks.
 */
fun shareFile(context: Context, path: String, mime: String = "*/*") {
    val file = File(path)
    if (!file.isFile) return
    val authority = context.packageName + ".fileprovider"
    val uri = runCatching { FileProvider.getUriForFile(context, authority, file) }.getOrNull()
        ?: return
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, null))
}
