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

        private const val TAG = "SindbadLaunch"

        /** How many finished attempts are kept. Enough to see a pattern, not a diary. */
        const val KEPT = 5

        fun path(context: Context): File = log(context).live

        private fun log(context: Context): AttemptLog = AttemptLog(File(context.filesDir, "launch"))

        /**
         * Starts a new attempt: the one still on disk belongs to the last launch,
         * and it is kept rather than overwritten. A second launch used to erase
         * the first one's evidence, which meant a person could not show what
         * happened last time without reproducing it.
         */
        fun begin(context: Context, instance: String, step: String) {
            runCatching { log(context).begin(instance, step) }
                .onFailure { error -> Log.w(TAG, "could not keep the attempt record: ${error.message}") }
        }

        /** Moves the live record, if there is one, into the kept history. */
        fun archive(context: Context) {
            runCatching { log(context).archive() }
                .onFailure { error -> Log.w(TAG, "could not keep the attempt record: ${error.message}") }
        }

        /** Records where the attempt is. Called before the handover and at every stage. */
        fun record(
            context: Context,
            instance: String,
            stage: LaunchRun.Stage?,
            step: String,
            reason: String? = null,
        ) {
            Log.i(TAG, "attempt $instance stage=${stage?.name ?: "PREPARING"} step=$step")
            runCatching { log(context).record(instance, stage?.name, step, reason) }
                .onFailure { error -> Log.w(TAG, "could not write the attempt record: ${error.message}") }
        }

        /**
         * The attempt came back with a result the app can show, so nothing is
         * owed here: it moves to the kept history and the live slot empties.
         */
        fun clear(context: Context) {
            runCatching { log(context).clear() }
                .onFailure { error -> Log.w(TAG, "could not clear the attempt record: ${error.message}") }
        }

        /** The attempt that never came back, if there is one. */
        fun read(context: Context): LaunchAttempt? = log(context).read()

        /** The attempts that came before this one, newest first. */
        fun history(context: Context, limit: Int = KEPT): List<LaunchAttempt> =
            log(context).history(limit)
    }
}

/**
 * The attempt record's files: a directory in, files out, no Context and no
 * logging.
 *
 * This exists so the part that can be wrong can be tested without a device. What
 * goes wrong here is not the writing, it is the keeping: an attempt overwritten
 * by the next one, a kept history that grows without limit, a corrupt file that
 * takes the whole screen down instead of being skipped. Those are file problems
 * and they are worth a test, so the file logic is separated from the Android
 * surface that supplies the directory.
 */
class AttemptLog(private val root: File) {

    companion object {
        const val FILE_NAME = "last-attempt.json"
    }

    /** The record for the attempt happening now, or the one that never came back. */
    val live: File get() = File(root, FILE_NAME)

    private val kept: File get() = File(root, "attempts")

    fun begin(instance: String, step: String) {
        archive()
        record(instance, stageName = null, step = step)
    }

    fun record(
        instance: String,
        stageName: String?,
        step: String,
        reason: String? = null,
        at: Long = System.currentTimeMillis(),
    ) {
        val json = JSONObject()
            .put("schema", LaunchAttempt.SCHEMA)
            .put("instance", instance)
            .put("stage", stageName ?: "PREPARING")
            .put("step", step)
            .put("at", at)
            .put("reason", reason ?: JSONObject.NULL)
        live.parentFile?.mkdirs()
        live.writeText(json.toString())
    }

    /** Moves the live record, if there is one, into the kept history. */
    fun archive() {
        if (!live.isFile) return
        val text = runCatching { live.readText() }.getOrNull() ?: return
        val at = runCatching { JSONObject(text).optLong("at", 0L) }.getOrDefault(0L)
        val name = if (at > 0L) "attempt-$at.json" else "attempt-${System.currentTimeMillis()}.json"
        kept.mkdirs()
        File(kept, name).writeText(text)
        prune()
    }

    /** Keeps the newest [LaunchAttempt.KEPT] records and drops the rest. */
    private fun prune() {
        kept.listFiles().orEmpty()
            .filter { it.isFile }
            .sortedByDescending { it.name }
            .drop(LaunchAttempt.KEPT)
            .forEach { runCatching { it.delete() } }
    }

    fun clear() {
        archive()
        live.delete()
    }

    fun read(): LaunchAttempt? = parse(runCatching { live.readText() }.getOrNull())

    /** The attempts that came before this one, newest first. */
    fun history(limit: Int = LaunchAttempt.KEPT): List<LaunchAttempt> =
        kept.listFiles().orEmpty()
            .filter { it.isFile }
            .sortedByDescending { it.name }
            .take(limit)
            .mapNotNull { parse(runCatching { it.readText() }.getOrNull()) }

    private fun parse(text: String?): LaunchAttempt? {
        if (text.isNullOrBlank()) return null
        val json = runCatching { JSONObject(text) }.getOrNull() ?: return null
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
