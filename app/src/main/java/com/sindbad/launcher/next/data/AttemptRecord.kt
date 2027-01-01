package com.sindbad.launcher.next.data

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * The record of a launch that is in progress, so an attempt that never returns still
 * leaves something behind.
 *
 * The JVM ends the process on its own failure paths: `System.exit(1)` from inside it
 * takes the whole app with it, card, log and all. A file written before each step
 * survives that, and the next start of the screen can say where the last attempt
 * stopped. It is cleared only when the engine returns, which is the one case where the
 * card is there to speak for itself.
 */
object AttemptRecord {

    private const val TAG = "SindbadLaunch"
    private const val FILE = "launch-attempt.json"

    private fun file(context: Context): File = File(context.filesDir, FILE)

    /** Starts a record and logs the first stage. Called before anything can end the process. */
    fun begin(context: Context, instanceId: String) {
        write(context, instanceId, "PARSING")
        Log.i(TAG, "attempt started for $instanceId")
    }

    /** Records the stage that is being entered, and says so in logcat. */
    fun stage(context: Context, instanceId: String, stage: String) {
        Log.i(TAG, "stage $stage")
        write(context, instanceId, stage)
    }

    /** The engine returned, so the card is the record now. */
    fun clear(context: Context) {
        val file = file(context)
        if (file.exists()) file.delete()
    }

    /**
     * The record of an attempt that never returned, as a line for the screen, or null
     * when the last attempt ended normally.
     */
    fun leftover(context: Context): String? {
        val file = file(context)
        if (!file.isFile) return null
        return runCatching {
            val json = JSONObject(file.readText())
            val stage = json.optString("stage", "unknown")
            val instance = json.optString("instance", "unknown")
            val started = json.optString("started", "")
            "The last launch of $instance ended without returning at stage $stage" +
                (if (started.isBlank()) "" else ", started $started") +
                ". It ended the app instead of reporting, so there is no card for it."
        }.getOrNull()
    }

    private fun write(context: Context, instanceId: String, stage: String) {
        runCatching {
            val json = JSONObject()
            json.put("instance", instanceId)
            json.put("stage", stage)
            json.put("started", java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                .format(java.util.Date()))
            file(context).writeText(json.toString())
        }.onFailure { Log.w(TAG, "could not write the attempt record: ${it.message}") }
    }
}
