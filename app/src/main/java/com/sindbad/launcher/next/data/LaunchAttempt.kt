package com.sindbad.launcher.next.data

import android.content.Context
import android.util.Log
import com.sindbad.engine.exec.LaunchRun
import java.io.File
import org.json.JSONObject

/**
 * What the last launch attempt had got to, written down as it happens.
 *
 * A launch runs the JVM in this process, so when the JVM ends the process ends:
 * the native exit path reports the outcome and then takes the app with it. That
 * means the app cannot show a card for the attempt that just ended, and a screen
 * that pretends nothing happened is worse than one that says what it knows.
 *
 * So the attempt is a small file, updated at every stage and cleared when the
 * engine returns a result the app can render. A file still there on the next
 * start is an attempt that never came back.
 *
 * The stage names are the engine's own `LaunchRun.Stage` values, so the record
 * and the log lines use one vocabulary rather than two.
 */
data class LaunchAttempt(
    val instance: String,
    val stage: String,
    val step: String,
    val at: Long,
    val reason: String?,
) {
    companion object {

        const val SCHEMA = 1

        private const val FILE_NAME = "last-attempt.json"
        private const val TAG = "SindbadLaunch"

        fun path(context: Context): File = File(File(context.filesDir, "launch"), FILE_NAME)

        /** Records where the attempt is. Called before the handover and at every stage. */
        fun record(
            context: Context,
            instance: String,
            stage: LaunchRun.Stage?,
            step: String,
            reason: String? = null,
        ) {
            val name = stage?.name ?: "PREPARING"
            Log.i(TAG, "attempt $instance stage=$name step=$step")
            val json = JSONObject()
                .put("schema", SCHEMA)
                .put("instance", instance)
                .put("stage", name)
                .put("step", step)
                .put("at", System.currentTimeMillis())
                .put("reason", reason ?: JSONObject.NULL)
            runCatching {
                val file = path(context)
                file.parentFile?.mkdirs()
                file.writeText(json.toString())
            }.onFailure { error ->
                Log.w(TAG, "could not write the attempt record: ${error.message}")
            }
        }

        /** The attempt came back with a result the app can show, so nothing is owed. */
        fun clear(context: Context) {
            runCatching { path(context).delete() }
        }

        /** The attempt that never came back, if there is one. */
        fun read(context: Context): LaunchAttempt? {
            val file = path(context)
            if (!file.isFile) return null
            val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
            // A JSON null is not the string "null": the record writes null for a
            // reason it does not have, and optString would have turned that into
            // four characters that then travelled into the shared text.
            fun text(key: String): String =
                if (json.isNull(key)) "" else json.optString(key, "")
            return LaunchAttempt(
                instance = text("instance"),
                stage = text("stage"),
                step = text("step"),
                at = json.optLong("at", 0L),
                reason = text("reason").ifBlank { null },
            )
        }
    }
}
