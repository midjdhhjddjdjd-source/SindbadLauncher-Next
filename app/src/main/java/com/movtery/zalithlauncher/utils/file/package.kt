@file:JvmName("FileUtils")

package com.movtery.zalithlauncher.utils.file

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/**
 * OURS, not 10.8.11's. An adapter.
 *
 * The three file helpers the borrowed window files call. Each forwards to the platform or
 * to our own components; none of them decides anything.
 *
 * Keep this dumb.
 */

fun ensureParentDirectory(file: File): Boolean = file.parentFile?.let { parent ->
    if (parent.isDirectory) true else parent.mkdirs()
} ?: true

fun readString(file: File): String = if (file.isFile) file.readText() else ""

/** Their callers also read a stream through this name. */
fun java.io.InputStream.readString(): String = use { it.readBytes().toString(Charsets.UTF_8) }

/** Their callers use both a top-level and a receiver form. */
fun File.ensureParentDirectory(): Boolean = ensureParentDirectory(this)

/**
 * Shares a file through our FileProvider. The authority is the one declared in the
 * manifest; a borrowed caller that has a file and wants the share sheet gets ours.
 */
fun shareFile(context: Context, file: File, mimeType: String = "application/octet-stream") {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
