package com.sindbad.launcher.next.data

import android.content.Context
import com.sindbad.engine.exec.LaunchRun
import com.sindbad.engine.exec.RuntimeLoader
import com.sindbad.engine.exec.VmLauncher
import com.sindbad.engine.plan.LaunchPlan
import com.sindbad.engine.plan.PlanParseResult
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
        instanceId: String,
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
        return LaunchRun.run(
            planMap = planMap,
            platform = AndroidPlatformExec(context, instanceId),
            cancelled = cancelled,
            onStage = { stage ->
                // The record and the logcat line happen here rather than in the
                // screen: this is the one place every stage passes through.
                LaunchAttempt.record(context, instanceId, stage, step = stage.name)
                onStage(stage)
            },
        )
    }

    /**
     * Runs the smallest JVM invocation there is, through the same preparation and the same
     * entry point the launch uses. Returns the exit code and, when it failed before the JVM
     * started, the reason.
     */
    fun selfCheck(planJson: String, instanceId: String): Pair<Int, String?> {
        NativeBridge.ensureLoaded()?.let { return -1 to "the launch native library did not load: $it" }
        val parsed = LaunchPlan.parse(toMap(JSONObject(planJson)))
        if (parsed !is PlanParseResult.Ok) {
            return -1 to "the plan did not parse, so there was nothing to start"
        }
        val platform = AndroidPlatformExec(context, instanceId)
        RuntimeLoader.prepare(platform, parsed.plan.java)?.let { return -1 to it }
        val binary = java.io.File(java.io.File(parsed.plan.java.home, "bin"), "java").path
        val code = VmLauncher.launchJVM(arrayOf(binary, "-version", "-XshowSettings:properties"))
        return code to null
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
