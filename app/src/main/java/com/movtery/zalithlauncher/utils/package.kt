@file:JvmName("Utils")

package com.movtery.zalithlauncher.utils

/**
 * OURS, not 10.8.11's. An adapter.
 *
 * Two free functions the borrowed window files call by name. They forward to our own
 * behaviour rather than reimplementing theirs.
 *
 * Keep this dumb.
 */

/** Their progress dialog has no counterpart here; the launch screen owns progress. */
@Suppress("UNUSED_PARAMETER")
fun killProgress(any: Any? = null) = Unit
