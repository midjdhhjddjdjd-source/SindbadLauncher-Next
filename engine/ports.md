# The ports

The engine talks to the host through three interfaces. Everything else it needs
arrives as data in the LaunchTarget or the LaunchPlan.

## Why three and not five

The earlier count was five seams: version, settings, strings, UI, progress. Two of
them stop being ports once the contract exists.

- **The version model** is `LaunchTarget`. Data, validated, no interface.
- **Settings** are `LaunchTarget.settings`. Data, validated, no interface.

A port is only for something the engine cannot carry as a value: text it must show
in the user's language, questions it must ask the user, and progress it must
report. Those are host services, not data.

## StringsPort

The engine holds no resources. Every string it shows is an id the host resolves,
so Arabic and English live with the rest of the app's translations.

```kotlin
enum class EngineText {
    PreflightCancel, PreflightContinue, PreflightSwitchRenderer, PreflightMoreWarnings,
    PreflightAssetsTitle, PreflightAssetsObjectsBody, PreflightAssetsIndexMissingBody,
    PreflightGlesRequiredTitle, PreflightGlesRequiredBody,
    PreflightForcedMsaaTitle, PreflightForcedMsaaBody,
    PreflightBufferTexturesTitle, PreflightBufferTexturesBody,
    PreflightRendererLibraryMissingTitle, PreflightRendererLibraryMissingBody,
    PreflightRendererLibraryMissingWarnTitle, PreflightRendererLibraryMissingWarnBody,
    RuntimePreflightTitle, RuntimePreflightOk, RuntimePreflightMissing, RuntimePreflightExplicitMissing,
    UnpackDownloadingRuntime, UnpackJre8, UnpackJre17, UnpackJre21, UnpackJre25,
    AccountLoggingIn, LaunchCheckingEnvironment, LaunchPreflightTitle, LaunchGame,
    VerifyGameFiles, VerifyFailed, DecisionLayerChecking,
    RendererRecommendMali, RendererRecommendLowRam, RendererRecommendDefault,
    RendererFallbackNotice,
    NoFrameTitle, NoFrameMessage, NoFrameWait, NoFramePick, NoFramePicked,
    AutoPickRuntimeFailed, GenericError, GenericConfirm, GenericCancel
}

interface StringsPort {
    fun resolve(text: EngineText, vararg args: Any): String
}
```

That is the full set the engine uses today: 46 ids, taken from the call sites
rather than from a resource dump.

## UiPort

The questions the launch raises while it runs. All suspend, because the engine is
mid-flow when it asks and must not block a thread.

```kotlin
interface UiPort {
    /** Renderer warnings from the pre-launch check. False cancels the launch. */
    suspend fun confirmPreflight(warnings: List<PreflightWarning>): Boolean

    /** Offer a different renderer. Null means the user cancelled. */
    suspend fun chooseRenderer(current: String, candidates: List<String>): String?

    /** A more detailed warning the user has to acknowledge. */
    suspend fun confirmMore(warnings: List<PreflightWarning>): Boolean

    /** Mods incompatible with this version. False cancels. */
    suspend fun confirmMods(findings: List<ModFinding>): Boolean

    /** Credentials need a fresh sign-in. */
    suspend fun requestRelogin(accountId: String)

    /** The game has been up for a while without drawing. True keeps waiting. */
    suspend fun askKeepWaiting(waitedSeconds: Int): Boolean
}
```

The pre-frame screen is not part of this port. It is a destination, not a question,
and the engine hands its outcome to the host as a typed result.

## ProgressPort

What the launch reports while it works. This is also where the downloader's byte
counts belong, since the same surface carries them.

```kotlin
interface ProgressPort {
    fun phase(text: EngineText, vararg args: Any)
    fun message(text: EngineText, vararg args: Any)
    fun progress(fraction: Float?)
    fun bytes(done: Long, total: Long)
    fun step(name: String, done: Long, total: Long)
}
```

## What the host does with the result

The engine returns one of:

```kotlin
sealed interface LaunchOutcome {
    data object DrewAFrameExitedCleanly : LaunchOutcome
    data class Crashed(val exitCode: Int, val isSignal: Boolean) : LaunchOutcome
    data class DiedBeforeAFrame(val exitCode: Int, val logPath: String) : LaunchOutcome
    data object Cancelled : LaunchOutcome
    data class PlanRejected(val expectedSchema: Int, val foundSchema: Int?, val reason: String) : LaunchOutcome
}
```

`DiedBeforeAFrame` is what the pre-frame screen renders. It carries the log path so
the screen can offer Share log and Open log without another lookup, and nothing in
the new codebase may call it a crash.
