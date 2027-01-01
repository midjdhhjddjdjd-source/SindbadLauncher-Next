package com.movtery.zalithlauncher.utils.logging

import android.util.Log

/**
 * OURS, not 10.8.11's. An adapter.
 *
 * The borrowed window files log through this name. It forwards to the Android log with the
 * same tag the rest of our launch path uses, so their lines and ours sit together in the
 * same place instead of in two.
 *
 * Keep this dumb: no filtering, no files, no decisions. The launch log file is written by
 * our own recorder; this is the path that already goes to logcat.
 */
object Logger {
    private const val TAG = "SindbadWindow"

    fun info(message: String) = Log.i(TAG, message)
    fun warning(message: String) = Log.w(TAG, message)
    fun error(message: String) = Log.e(TAG, message)
    fun error(message: String, throwable: Throwable) = Log.e(TAG, message, throwable)

    // Their callers use printf-style arguments as well as plain strings. Both shapes go to
    // the same place; the formatting is theirs, the destination is ours.
    fun info(pattern: String, vararg args: Any?) = Log.i(TAG, String.format(pattern, *args))
    fun warning(pattern: String, vararg args: Any?) = Log.w(TAG, String.format(pattern, *args))
    fun error(pattern: String, vararg args: Any?) = Log.e(TAG, String.format(pattern, *args))
}
