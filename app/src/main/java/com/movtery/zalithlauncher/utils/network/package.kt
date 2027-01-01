@file:JvmName("NetworkUtils")

package com.movtery.zalithlauncher.utils.network

import android.content.Context
import android.content.Intent
import android.net.Uri

/**
 * OURS, not 10.8.11's. An adapter.
 *
 * Opens a link in whatever the device uses for links. Forwarded, not reimplemented.
 *
 * Keep this dumb.
 */
fun android.app.Activity.openLink(url: String) = openLink(this as Context, url)

/** Their callers pass a MIME type as well; the platform chooser does not need it. */
@Suppress("UNUSED_PARAMETER")
fun android.app.Activity.openLink(url: String, mimeType: String) = openLink(this as Context, url)

fun openPath(context: Context, path: String) = openLink(context, "file://$path")

fun openLink(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
