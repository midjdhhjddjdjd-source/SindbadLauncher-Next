package com.sindbad.launcher.next.data

import com.sindbad.engine.exec.LaunchRun
import org.json.JSONArray
import org.json.JSONObject

/**
 * Runs a plan through the engine and reports what it came to.
 *
 * The plan arrives from Rust as JSON; the engine takes a Map, so it is converted
 * once here and never seen as text again. The stages come from the engine as it
 * goes, so the caller shows the engine's order rather than a copy of it.
 */
class LaunchRunner {

    fun run(
        planJson: String,
        onStage: (LaunchRun.Stage) -> Unit,
        cancelled: () -> Boolean = { false },
    ): LaunchRun.Result {
        val planMap = toMap(JSONObject(planJson))
        return LaunchRun.run(
            planMap = planMap,
            platform = AndroidPlatformExec(),
            cancelled = cancelled,
            onStage = onStage,
        )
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
