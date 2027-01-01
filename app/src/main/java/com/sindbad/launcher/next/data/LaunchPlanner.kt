package com.sindbad.launcher.next.data

import android.content.Context
import com.sindbad.launcher.next.core.CoreException
import com.sindbad.launcher.next.core.CoreJson
import com.sindbad.launcher.next.core.PlanPreview
import com.sindbad.launcher.next.core.RustCore
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Asks Rust for the launch plan of an installed instance.
 *
 * Everything that is a decision lives on the other side of the bridge: the
 * runtime choice, the render size, the classpath, the argument array. This class
 * only collects the facts a device has, and passes on Rust's answer, including a
 * refusal, unchanged.
 */
class LaunchPlanner(private val context: Context, private val store: InstanceStore) {

    sealed interface Outcome {
        data class Ready(
            val plan: PlanPreview,
            val planJson: String,
            /** What the seal noted about the runtime the plan chose. */
            val runtimeWarnings: List<String> = emptyList(),
        ) : Outcome
        data class Refused(val reason: String) : Outcome
    }

    /**
     * Switches the instance to the other renderer this build ships, and returns its id.
     *
     * The card that offers this exists because "the renderer could not open a context"
     * is only useful with a next step attached. Telling a person to go and find the
     * setting is not a next step.
     */
    fun switchRenderer(instanceId: String): String? = runCatching {
        val config = store.config(instanceId)
        val settings = config.optJSONObject("settings") ?: return@runCatching null
        val current = settings.optString("renderer").ifBlank { "ltw" }
        val next = com.sindbad.engine.renderer.RendererRegistry.ALL
            .map { it.id }
            .firstOrNull { it != current }
            ?: return@runCatching null
        settings.put("renderer", next)
        config.put("settings", settings)
        store.save(instanceId, config)
        next
    }.getOrNull()

    fun plan(instanceId: String): Outcome {
        val gameDir = store.gameDir(instanceId)
        val config = runCatching { store.config(instanceId) }.getOrNull()
        // The folder name is a field, not the instance id: a rename moves both,
        // and reading the id here would look for a folder the install moved away.
        val versionDir = config?.optString("versionDirName")?.takeIf { it.isNotBlank() }
            ?: instanceId
        val versionJson = File(gameDir, "versions/$versionDir/$versionDir.json")
        if (!versionJson.isFile) {
            return Outcome.Refused("نسخة اللعبة غير مثبتة كاملة: ${versionJson.name} مو موجود")
        }
        val target = try {
            CoreJson.parseTarget(
                RustCore.nativeLaunchTarget(File(store.root, instanceId).path, "release", 100L),
            )
        } catch (error: CoreException) {
            return Outcome.Refused(error.message ?: "تعذّر بناء هدف التشغيل")
        }
        return try {
            val reply = RustCore.nativeLaunchPlanForDevice(
                target,
                inputs(instanceId, target, config).toString(),
                versionJson.readText(),
            )
            val plan = CoreJson.parsePlan(reply)
            val warnings = runCatching {
                CoreJson.parseRuntimes(RustCore.nativeRuntimeList(File(context.filesDir, "runtimes").path))
                    .firstOrNull { it.id == plan.runtimeName }
                    ?.warnings
                    ?: emptyList()
            }.getOrDefault(emptyList())
            Outcome.Ready(
                plan = plan,
                planJson = CoreJson.planJson(reply),
                runtimeWarnings = warnings,
            )
        } catch (error: CoreException) {
            Outcome.Refused(error.message ?: "تعذّر بناء خطة التشغيل")
        }
    }

    /**
     * The instance's own render size, taken from the target the core resolved. It is
     * sent to the plan explicitly because a per-instance setting that the plan
     * silently replaces with the launcher-wide default is worse than not offering it.
     * `null` for either value means "no instance value", and the plan falls back to
     * the global default itself.
     */
    /**
     * Records that this instance is being launched. Called at the handover, not
     * when the screen opens: opening a plan is not playing.
     */
    fun recordPlayed(instanceId: String) {
        runCatching { store.markPlayed(instanceId) }
    }

    private fun instanceRenderSize(targetJson: String): Triple<Int?, Int?, Int?> {
        val settings = runCatching { JSONObject(targetJson).optJSONObject("settings") }.getOrNull()
            ?: return Triple(null, null, null)
        val ratio = settings.optInt("resolution_ratio", 0).takeIf { it > 0 }
        if (settings.optString("resolution_rule") != "custom") return Triple(ratio, null, null)
        val width = settings.optInt("custom_width", 0).takeIf { it > 0 }
        val height = settings.optInt("custom_height", 0).takeIf { it > 0 }
        return Triple(ratio, width, height)
    }

    /**
     * The launcher-wide render scale. Read from the core on every plan so a change on a
     * settings screen takes effect on the next launch without a restart, and so the plan
     * screen never shows a number nobody chose.
     */
    private fun globalResolutionRatio(): Int = runCatching {
        val reply = RustCore.nativeGlobalDefaults(store.root.path, store.deviceRamMb())
        val defaults = org.json.JSONObject(reply).optJSONObject("defaults")
        defaults?.optInt("resolution_ratio", 100)?.takeIf { it > 0 } ?: 100
    }.getOrDefault(100)

    private fun inputs(instanceId: String, targetJson: String, config: JSONObject?): JSONObject {
        val settings = config?.optJSONObject("settings")
        // The renderer and the player name are the instance's, chosen on its
        // settings screen. The fallbacks are only for a config that predates them.
        val rendererId = settings?.optString("renderer")?.takeIf { it.isNotBlank() } ?: "ltw"
        val playerName = config?.optString("playerName")?.takeIf { it.isNotBlank() } ?: "Player"
        val gameDir = store.gameDir(instanceId)
        val (screenWidth, screenHeight) = screenSize()
        val runtimesRoot = File(context.filesDir, "runtimes")
        val (instanceRatio, customWidth, customHeight) = instanceRenderSize(targetJson)
        // A runtime the instance names wins over the version's own requirement; blank
        // means "whatever the version asks for", which is the default.
        val runtimeOverride = settings?.optString("java_runtime")?.takeIf { it.isNotBlank() }
        val body = JSONObject()
            .put("launchId", "preview-${System.currentTimeMillis()}")
            .put("runtimesRoot", runtimesRoot.path)
            .put("deviceTotalRamMb", store.deviceRamMb())
            .put("screenWidth", screenWidth)
            .put("screenHeight", screenHeight)
            // The launcher-wide default, from the config the first run wrote, rather
            // than a number baked in here. A weak device's 80% profile is the reason
            // the value exists at all, and hardcoding 100 made it impossible to apply.
            .put("globalResolutionRatio", globalResolutionRatio())
            .put("assetsDir", File(gameDir, "assets").path)
            .put("nativesDir", File(gameDir, "natives/$instanceId").path)
            .put("lwjglNativesDir", File(gameDir, "lwjgl").path)
            .put("lwjglVersion", "3.4.3")
            .put("resolvConf", File(gameDir, "resolv.conf").path)
            .put("nativeLibraryDir", context.applicationInfo.nativeLibraryDir)
            .put("classpath", JSONArray())
            .put("archHint", android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "aarch64")
            .put("rendererId", rendererId)
            .put("accountUsername", playerName)
            .put("accountUuid", "00000000-0000-0000-0000-000000000000")
            .put("accountTokenSubstituted", true)
            .put("args", JSONArray())
            .put("env", JSONObject())
            // The engine binds exactly these keys at exec time. DALVIK_JAVAVM is
            // the live JavaVM pointer the runtime's own code reads. The other
            // handle the engine knows, DALVIK_APPLICATION, has no producer in
            // this build, so asking for it would only buy a refusal.
            .put("runtimeBoundEnv", JSONArray().put("DALVIK_JAVAVM"))
            .put("engineLibraries", JSONArray().put(File(context.applicationInfo.nativeLibraryDir, "libopenal.so").path))
            .put("cwd", gameDir.path)
            .put("logPath", LaunchProtocol.logPath(context, instanceId).path)
            .put("markerDir", File(context.cacheDir, "launch-markers").path)
        if (runtimeOverride != null) body.put("javaRuntimeOverride", runtimeOverride)
        if (instanceRatio != null) body.put("resolutionRatio", instanceRatio)
        if (customWidth != null) body.put("customWidth", customWidth)
        if (customHeight != null) body.put("customHeight", customHeight)
        return body
            // One record, one path: the app writes the attempt as it goes, and the
            // plan carries the same file so the engine and the app cannot disagree
            // about where the last attempt is written down.
            .put("launchRecordPath", LaunchAttempt.path(context).path)
            .put("offlineAccountLogin", true)
            .put("enableTouchProxy", true)
            .put("fpeEmulatorModDetected", false)
            .put("useLocalLanguage", true)
            .put("hasVulkanBackend", false)
    }

    /**
     * The screen in pixels, not the app's window.
     *
     * `resources.displayMetrics` reports the window, which on the emulator was
     * 720 x 1446 of a 720 x 1616 screen because the system bars are taken out.
     * The plan scales the render size from these numbers, so a window height
     * gave 576 x 1157 where the screen's own 0.8 is 576 x 1293, and the game
     * would have drawn into a letterbox. The maximum window metrics are the
     * whole screen, which is what the engine needs.
     */
    private fun screenSize(): Pair<Int, Int> {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            val manager = context.getSystemService(android.view.WindowManager::class.java)
            val bounds = manager?.maximumWindowMetrics?.bounds
            if (bounds != null && bounds.width() > 0 && bounds.height() > 0) {
                return bounds.width() to bounds.height()
            }
        }
        val metrics = context.resources.displayMetrics
        return metrics.widthPixels to metrics.heightPixels
    }
}
