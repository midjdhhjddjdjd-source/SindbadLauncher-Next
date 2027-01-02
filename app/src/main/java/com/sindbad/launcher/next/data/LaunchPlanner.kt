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
class LaunchPlanner(
    private val context: Context,
    private val store: InstanceStore,
    /**
     * The account decision, injected so the plan's account fields can be tested
     * without a device. The resolver is tested on its own; this is the seam that
     * proves the plan uses its answer instead of quietly building an offline
     * launch.
     */
    private val resolveSession: (offlineName: String) -> AccountSession = { name ->
        deviceSession(context, name)
    },
) {

    sealed interface Outcome {
        data class Ready(
            val plan: PlanPreview,
            val planJson: String,
            /** What the seal noted about the runtime the plan chose. */
            val runtimeWarnings: List<String> = emptyList(),
        ) : Outcome
        data class Refused(val reason: String) : Outcome

        /**
         * The account is the blocker, not the instance. Each of these is a card
         * with its own action, so they are not folded into [Refused]: the plan
         * was never built, and no plan should be built with a token that is not
         * usable.
         */
        data class AccountRefused(val card: AccountRefusal) : Outcome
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
        val versionDir = InstanceVersionDir.of(config, instanceId)
        val versionJson = InstanceVersionDir.versionJson(gameDir, versionDir)
        if (!versionJson.isFile) {
            return Outcome.Refused("نسخة اللعبة غير مثبتة كاملة: ${versionJson.name} مو موجود")
        }
        // The account is decided before the plan is asked for, and after the
        // local checks: a missing version is a fact about this device that costs
        // nothing to establish, while resolving the session can reach Microsoft.
        //
        // Resolved exactly once. A second call would be a second refresh, and a
        // refresh rotates the token, so two calls in a row would leave the plan
        // carrying a token the next call had already replaced.
        val playerName = config?.optString("playerName")?.takeIf { it.isNotBlank() } ?: "Player"
        val session = resolveSession(playerName)
        val fields = AccountFields.of(session)
            ?: return Outcome.AccountRefused(
                when ((session as AccountSession.Refused).reason) {
                    RefuseReason.SessionExpired -> AccountRefusal.SessionExpired
                    RefuseReason.RefreshUnavailable -> AccountRefusal.Unreachable
                },
            )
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
                inputs(instanceId, target, config, fields).toString(),
                versionJson.readText(),
            )
            val plan = CoreJson.parsePlan(reply)
            // The renderer check runs here, before anything starts, because a renderer whose
            // library is missing otherwise fails much later as a black screen or as a loader
            // error from a name nobody recognises. Only the EGL library is required: the
            // plan's gl_library is SDL_OPENGL_LIBRARY, a hint 10.8.11 also sets to a file it
            // does not ship (docs/launch-path-audit.md), so requiring it would refuse every
            // launch for a library that has never been needed.
            val nativeDir = context.applicationInfo.nativeLibraryDir
            val renderer = com.sindbad.engine.renderer.RendererRegistry.byId(plan.rendererId)
            val rendererCheck = com.sindbad.engine.renderer.RendererCheck.check(
                probe = object : com.sindbad.engine.runtime.FileProbe {
                    override fun exists(path: String): Boolean = File(path).exists()
                },
                rendererId = plan.rendererId,
                glLibrary = null,
                eglLibrary = renderer?.eglLibrary,
                searchPath = listOf(nativeDir),
            )
            if (rendererCheck is com.sindbad.engine.renderer.RendererCheck.Result.MissingLibraries) {
                return Outcome.Refused(
                    "الرندر ${plan.rendererId} ناقص مكتبة: " + rendererCheck.libraries.joinToString(", "),
                )
            }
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
    /**
     * Quick play is for one launch.
     *
     * Joining a server writes it into the instance, because that is where the plan
     * reads it from; leaving it there would mean every later Play button quietly
     * joined that server too, which is not what a person asked for when they
     * tapped Play on the home screen. So it is cleared at the handover, once the
     * plan that carries it has been built.
     */
    fun clearQuickPlay(instanceId: String) {
        runCatching {
            val config = store.config(instanceId)
            if (!config.has("quickPlay")) return
            config.remove("quickPlay")
            store.save(instanceId, config)
        }
    }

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

    private fun inputs(
        instanceId: String,
        targetJson: String,
        config: JSONObject?,
        account: AccountFields,
    ): JSONObject {
        val settings = config?.optJSONObject("settings")
        // The player name is not read here any more: who is playing comes from the
        // account decision, and reading it in two places is how a signed-in launch
        // ends up with the offline name.
        //
        // Renderer and render scale come in three levels: the instance's own value,
        // then the launcher default from Settings, then the built-in one. Both go
        // through LauncherDefaults so the order cannot be reversed in one place and
        // not the other. The instance's render scale travels as its own key further
        // down; globalResolutionRatio is the launcher-level fallback under it.
        val defaults = runCatching { Preferences(context).launcherDefaults() }
            .getOrDefault(LauncherDefaults())
        val chosenRenderer = LauncherDefaults.rendererFor(settings?.optString("renderer"), defaults)
        // Then the decision: a renderer that already failed to draw a frame on this
        // device is not tried again while another one has no such record. The
        // instance's setting is untouched; what changes is which renderer this launch
        // starts on, and the settings screen says so in words.
        val rendererId = runCatching {
            val catalog = store.renderers().map { it.id }
            val attempts = LaunchAttempt.history(context)
                .filter { it.instance == instanceId }
            RendererPolicy.decide(chosenRenderer, catalog, attempts).rendererId
        }.getOrDefault(chosenRenderer)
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
            .put("globalResolutionRatio", LauncherDefaults.ratioFor(null, defaults))
            .put("assetsDir", File(gameDir, "assets").path)
            .put("nativesDir", File(gameDir, "natives/$instanceId").path)
            .put("lwjglNativesDir", File(gameDir, "lwjgl").path)
            .put("lwjglVersion", "3.4.3")
            .put("resolvConf", File(gameDir, "resolv.conf").path)
            .put("nativeLibraryDir", context.applicationInfo.nativeLibraryDir)
            // TMPDIR and HOME: Android has no /tmp, and java.io.tmpdir defaults to it.
            // 10.8.11 sets both for the same reason; the plan turns them into the game's
            // environment rather than the launcher's.
            .put("tmpDir", context.cacheDir.path)
            .put("homeDir", context.filesDir.path)
            .put("classpath", JSONArray())
            .put("archHint", android.os.Build.SUPPORTED_ABIS.firstOrNull() ?: "aarch64")
            .put("rendererId", rendererId)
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
        // Quick play, from the instance, as the address the game joins. The mode is checked
        // here rather than trusted: a config written by an older build, or by hand, may name
        // a mode this build does not send, and sending its target anyway would join something
        // the person did not ask for.
        val quickPlay = config?.optJSONObject("quickPlay")
        if (quickPlay?.optString("mode") == "server") {
            quickPlay.optString("target").takeIf { it.isNotBlank() }?.let { body.put("quickPlay", it) }
        }
        if (runtimeOverride != null) body.put("javaRuntimeOverride", runtimeOverride)
        if (instanceRatio != null) body.put("resolutionRatio", instanceRatio)
        if (customWidth != null) body.put("customWidth", customWidth)
        if (customHeight != null) body.put("customHeight", customHeight)
        // The account fields go in as one block, from the one place that knows
        // their key names: they are a wire contract, and serde ignores a key it
        // does not recognise, so a misspelling here would launch without the
        // token rather than fail.
        account.putInto(body)
        return body
            // One record, one path: the app writes the attempt as it goes, and the
            // plan carries the same file so the engine and the app cannot disagree
            // about where the last attempt is written down.
            .put("launchRecordPath", LaunchAttempt.path(context).path)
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

/** Which of the two account cards a refusal is. */
enum class AccountRefusal {
    /** The refresh was refused: the person signs in again. */
    SessionExpired,

    /** The network failed while renewing: nothing is wrong with the account. */
    Unreachable,
}

/**
 * The real account decision, with the device's store and Microsoft behind it.
 *
 * A refresh that succeeds is written back before the plan is built. The token
 * rotates, so a refresh that was not kept would be repeated on every launch and
 * a rotated refresh token would be lost the next time the app started.
 */
private fun deviceSession(context: Context, offlineName: String): AccountSession {
    val accounts = AccountStore(context)
    val auth = MicrosoftAuth(AuthConfig.CLIENT_ID)
    return AccountSessionResolver(
        tokenProvider = { accounts.load() },
        refresh = { refreshToken ->
            val refreshed = auth.refresh(refreshToken)
            if (refreshed is MicrosoftAuth.Result.SignedIn) accounts.save(refreshed.token)
            refreshed
        },
        offlineName = offlineName,
    ).resolve()
}
