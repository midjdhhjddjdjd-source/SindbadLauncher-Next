package com.movtery.zalithlauncher.ui.components

import java.io.File

/**
 * OURS, not 10.8.11's. An adapter.
 *
 * Their file-writing code tells the UI that a file changed so a screen can reload it. Our
 * screens read the file system when they open, so there is nothing to notify.
 *
 * Keep this dumb.
 */
object LocalFileRevisions {
    fun notifyChanged(file: File) = Unit
}
