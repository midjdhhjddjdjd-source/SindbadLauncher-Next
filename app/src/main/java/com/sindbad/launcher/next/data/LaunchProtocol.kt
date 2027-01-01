package com.sindbad.launcher.next.data

import android.content.Context
import com.sindbad.engine.exec.LaunchRun
import java.io.File
import org.json.JSONObject

/**
 * The contract between the app and the process that runs the JVM.
 *
 * The JVM cannot run in the main process: a game that calls `System.exit`, or a
 * JVM that dies, would take the launcher with it, which is exactly what happened
 * before this existed. So the launch runs in `:game`, the plan goes in as an
 * intent extra, and the result comes back as a file. Nothing is shared through a
 * static, because the two sides are different processes and a static would only
 * look like it worked.
 *
 * The third case is the one that matters most: the child died and wrote nothing.
 * That is not a crash of the app and not a refusal; it is a launch that ended
 * without telling us why, and the record the child was writing at every stage is
 * what gets shown.
 */
data class LaunchResult(
    val kind: Kind,
    val outcome: String,
    val exitCode: Int?,
    val reason: String?,
    val logPath: String,
    val stage: String?,
    val runtimeName: String?,
    val javaHome: String?,
    val skippedLibraries: List<String> = emptyList(),
) {
    enum class Kind {
        /** The engine returned an outcome the card can render. */
        FINISHED,

        /** The engine refused to start the launch at all. */
        REFUSED,

        /** The child died without writing a result. */
        DIED,
    }
}

object LaunchProtocol {

    const val SCHEMA = 1

    /** The result the child writes, and the app reads. */
    const val EXTRA_PLAN = "com.sindbad.launcher.next.PLAN"
    const val EXTRA_MODE = "com.sindbad.launcher.next.MODE"

    /** The real launch. */
    const val MODE_LAUNCH = "launch"

    /**
     * The runtime self-check: the smallest JVM invocation there is, through the same
     * entry point the launch uses, in its own process. It answers one question the launch
     * cannot: whether this runtime starts at all on this device, separately from
     * Minecraft, the renderer and the classpath.
     */
    const val MODE_SELF_CHECK = "selfcheck"
    const val EXTRA_INSTANCE = "com.sindbad.launcher.next.INSTANCE"

    fun resultFile(context: Context): File =
        File(File(context.filesDir, "launch"), "result.json")

    /**
     * The launch log: one path, used by the plan, by the child's stdio redirect,
     * by the card and by the share.
     *
     * It lives with the instance rather than with the launch, because it is the
     * instance's log: the same file a person would look for after any attempt.
     */
    fun logPath(context: Context, instance: String): File =
        File(File(File(context.filesDir, "instances"), instance), "logs/latest_jvm.log")

    /** The last [lines] lines of that log, or null when there is no log yet. */
    fun logTail(context: Context, instance: String, lines: Int = 30): String? {
        val file = logPath(context, instance)
        if (!file.isFile) return null
        val text = runCatching { file.readText() }.getOrNull() ?: return null
        return text.lines().takeLast(lines).joinToString("\n").ifBlank { null }
    }

    /**
     * The last thing worth quoting from a log: not one of our own lines, not a debug line,
     * capped so a card stays a card. When a child dies inside the JVM this is usually the
     * whole answer, and it belongs on the card rather than behind a button.
     */
    fun lastWords(path: String, cap: Int = 240): String? {
        if (path.isBlank()) return null
        return runCatching {
            val file = File(path)
            if (!file.isFile) return null
            file.readLines()
                .lastOrNull { line ->
                    line.isNotBlank() &&
                        !line.startsWith("--- sindbad:") &&
                        !line.contains("[DEBUG]")
                }
                ?.take(cap)
        }.getOrNull()
    }

    fun clearResult(context: Context) {
        runCatching { resultFile(context).delete() }
    }

    /** Where the self-check writes what the runtime said. */
    fun selfCheckLog(context: Context): File =
        File(File(context.filesDir, "launch"), "selfcheck.log")

    fun selfCheckResult(context: Context): File =
        File(File(context.filesDir, "launch"), "selfcheck.json")

    /** The self-check's answer: did the runtime start, and what did it say first. */
    data class SelfCheck(val ok: Boolean, val exitCode: Int?, val firstLine: String)

    fun writeSelfCheck(context: Context, check: SelfCheck) {
        runCatching {
            selfCheckResult(context).writeText(
                JSONObject()
                    .put("ok", check.ok)
                    .put("exit_code", check.exitCode ?: JSONObject.NULL)
                    .put("first_line", check.firstLine)
                    .toString(),
            )
        }
    }

    fun readSelfCheck(context: Context): SelfCheck? {
        val file = selfCheckResult(context)
        if (!file.isFile) return null
        return runCatching {
            val json = JSONObject(file.readText())
            SelfCheck(
                ok = json.optBoolean("ok", false),
                exitCode = if (json.isNull("exit_code")) null else json.optInt("exit_code"),
                firstLine = json.optString("first_line", "").takeIf { it != "null" }.orEmpty(),
            )
        }.getOrNull()
    }

    fun clearSelfCheck(context: Context) {
        runCatching { selfCheckResult(context).delete() }
        runCatching { selfCheckLog(context).delete() }
    }

    /** Written by the child, once, when the engine returns. */
    fun writeResult(context: Context, instance: String, result: LaunchResult) {
        val json = JSONObject()
            .put("schema", SCHEMA)
            .put("instance", instance)
            .put("kind", result.kind.name)
            .put("outcome", result.outcome)
            .put("exit_code", result.exitCode ?: JSONObject.NULL)
            .put("reason", result.reason ?: JSONObject.NULL)
            .put("log_path", result.logPath)
            .put("stage", result.stage ?: JSONObject.NULL)
            .put("runtime_name", result.runtimeName ?: JSONObject.NULL)
            .put("java_home", result.javaHome ?: JSONObject.NULL)
            .put("skipped_libraries", result.skippedLibraries.joinToString("\u001f"))
        val file = resultFile(context)
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, file.name + ".tmp")
        temporary.writeText(json.toString())
        temporary.renameTo(file)
    }

    fun readResult(context: Context): LaunchResult? {
        val file = resultFile(context)
        if (!file.isFile) return null
        val json = runCatching { JSONObject(file.readText()) }.getOrNull() ?: return null
        val kind = runCatching { LaunchResult.Kind.valueOf(json.optString("kind")) }.getOrNull()
            ?: return null
        fun text(key: String): String? =
            if (json.isNull(key)) null else json.optString(key, "").ifBlank { null }

        return LaunchResult(
            kind = kind,
            outcome = json.optString("outcome", ""),
            exitCode = if (json.isNull("exit_code")) null else json.optInt("exit_code"),
            reason = text("reason"),
            logPath = json.optString("log_path", ""),
            stage = text("stage"),
            runtimeName = text("runtime_name"),
            javaHome = text("java_home"),
            skippedLibraries = json.optString("skipped_libraries", "")
                .split('\u001f')
                .filter { it.isNotBlank() },
        )
    }

    /** The result of a child that died without writing one. */
    fun diedResult(context: Context, instance: String): LaunchResult {
        val attempt = LaunchAttempt.read(context)
        return LaunchResult(
            kind = LaunchResult.Kind.DIED,
            outcome = "",
            exitCode = null,
            reason = attempt?.reason ?: lastWords(logPath(context, instance).path),
            logPath = logPath(context, instance).takeIf { it.isFile }?.path.orEmpty(),
            stage = attempt?.stage,
            runtimeName = null,
            javaHome = null,
        ).also {
            // The record is the evidence for this case, so it stays until the
            // person has seen the card: it is cleared when the next attempt starts.
        }
    }

    /** The engine's stage names, so the record and the log agree. */
    fun stageName(stage: LaunchRun.Stage?): String = stage?.name ?: "PREPARING"
}
