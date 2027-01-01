package com.sindbad.launcher.next.data

import android.content.Context
import android.util.Log
import org.json.JSONObject
import java.io.File

/**
 * The one file a person can share that explains a failure.
 *
 * Two writers use it and they never disagree about format because they never write the
 * same kind of line: the launch process appends lines that begin with a `--- sindbad:`
 * marker, and the JVM appends whatever it likes underneath. The file is opened in
 * append mode by both, so a JVM that truncates it is visible rather than silently
 * costing us the header.
 */
object LaunchLog {

    private const val TAG = "SindbadLaunch"

    /** Writes the header, and returns the path that was used. */
    fun open(context: Context, planJson: String, logPath: String): String {
        val target = logPath.ifBlank {
            File(File(context.filesDir, "launch"), "latest_jvm.log").path
        }
        runCatching {
            val file = File(target)
            file.parentFile?.mkdirs()
            if (!file.exists()) file.createNewFile()
            val plan = JSONObject(planJson)
            val java = plan.optJSONObject("java")
            val renderer = plan.optJSONObject("renderer")
            val args = plan.optJSONObject("exec")?.optJSONArray("args")
            val header = buildString {
                appendLine("--- sindbad: launch process, ${System.currentTimeMillis()}")
                appendLine("--- sindbad: runtime ${java?.optString("runtime_name").orEmpty()}")
                appendLine("--- sindbad: java home ${java?.optString("home").orEmpty()}")
                appendLine("--- sindbad: renderer ${renderer?.optString("id").orEmpty()}")
                appendLine("--- sindbad: ${args?.length() ?: 0} arguments")
                appendLine("--- sindbad: stage STARTING; everything below is the JVM's own output")
            }
            file.appendText(header)
        }.onFailure { Log.w(TAG, "could not write the launch log header: ${it.message}") }
        return target
    }

    /** Appends one line of ours, under the marker that says it is ours. */
    fun note(logPath: String, line: String) {
        if (logPath.isBlank()) return
        runCatching { File(logPath).appendText("--- sindbad: $line\n") }
            .onFailure { Log.w(TAG, "could not append to the launch log: ${it.message}") }
    }
}
