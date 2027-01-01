package com.sindbad.launcher.next.data

import android.content.Context
import com.sindbad.engine.exec.LaunchRun
import com.sindbad.engine.exec.NativeBridge
import org.json.JSONArray
import org.json.JSONObject

/**
 * Runs a plan through the engine and reports what it came to.
 *
 * The plan arrives from Rust as JSON; the engine takes a Map, so it is converted
 * once here and never seen as text again. The stages come from the engine as it
 * goes, so the caller shows the engine's order rather than a copy of it.
 */
class LaunchRunner(private val context: Context) {

    fun run(
        planJson: String,
        onStage: (LaunchRun.Stage) -> Unit,
        cancelled: () -> Boolean = { false },
    ): LaunchRun.Result {
        // The bridge has to be in the process and the exit trap registered before
        // anything starts: the trap is how the native side reports what the launch
        // came to, and a JVM that starts without it ends silently.
        NativeBridge.load()
        AndroidExitTrap.ensureRegistered(context)
        AndroidExitTrap.reset()

        val planMap = toMap(JSONObject(planJson))
        val instance = (planMap["target"] as? Map<*, *>)?.get("version_dir_name")?.toString().orEmpty()

        // Persist the attempt before anything can end the process, and keep the stage in
        // the file as the run advances: the JVM ends the process on its own failure paths,
        // and a launch that dies must still leave the place it died.
        AttemptRecord.begin(context, instance)
        val result = LaunchRun.run(
            planMap = planMap,
            platform = AndroidPlatformExec(context),
            cancelled = cancelled,
            onStage = { stage ->
                AttemptRecord.stage(context, instance, stage.name)
                onStage(stage)
            },
        )
        AttemptRecord.clear(context)
        return result
    }

    private fun toMap(json: JSONObject): Map<String, Any?> {
        val map = LinkedHashMap<String, Any?>(json.length())
        for (key in json.keys()) {
            map[key] = value(json.opt(key))
        }
        return map
    }

    private fun value(raw: Any?): Any? = when (raw) {
        null, JSONObject.NULL -> null
        is JSONObject -> toMap(raw)
        is JSONArray -> (0 until raw.length()).map { value(raw.opt(it)) }
        else -> raw
    }
}
