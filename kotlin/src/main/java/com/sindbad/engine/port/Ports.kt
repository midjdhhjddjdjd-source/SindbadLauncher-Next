/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine.port

/**
 * Every string the engine shows. The host resolves these to text, so the engine
 * holds no resources and Arabic lives with the rest of the app's translations.
 *
 * The set is exactly what the 10.8.11 engine uses, counted from its call sites.
 */
enum class EngineText {
    // Pre-launch check
    PreflightCancel,
    PreflightContinue,
    PreflightSwitchRenderer,
    PreflightMoreWarnings,
    PreflightAssetsTitle,
    PreflightAssetsObjectsBody,
    PreflightAssetsIndexMissingBody,
    PreflightGlesRequiredTitle,
    PreflightGlesRequiredBody,
    PreflightForcedMsaaTitle,
    PreflightForcedMsaaBody,
    PreflightBufferTexturesTitle,
    PreflightBufferTexturesBody,
    PreflightRendererLibraryMissingTitle,
    PreflightRendererLibraryMissingBody,
    PreflightRendererLibraryMissingWarnTitle,
    PreflightRendererLibraryMissingWarnBody,

    // Java runtime
    RuntimePreflightTitle,
    RuntimePreflightOk,
    RuntimePreflightMissing,
    RuntimePreflightExplicitMissing,
    UnpackDownloadingRuntime,
    UnpackJre8,
    UnpackJre17,
    UnpackJre21,
    UnpackJre25,
    AutoPickRuntimeFailed,

    // Launch phases
    AccountLoggingIn,
    LaunchCheckingEnvironment,
    LaunchPreflightTitle,
    LaunchGame,
    VerifyGameFiles,
    VerifyFailed,
    DecisionLayerChecking,

    // Renderer advice
    RendererRecommendMali,
    RendererRecommendLowRam,
    RendererRecommendDefault,
    RendererFallbackNotice,

    // No frame yet
    NoFrameTitle,
    NoFrameMessage,
    NoFrameWait,
    NoFramePick,
    NoFramePicked,

    // Generic
    GenericError,
    GenericConfirm,
    GenericCancel,
}

interface StringsPort {
    fun resolve(text: EngineText, vararg args: Any): String
}

/** One warning line from the pre-launch check. */
data class PreflightWarning(
    val title: EngineText,
    val body: EngineText,
    val args: List<Any> = emptyList(),
    /** True when this warning alone is enough to ask the user before continuing. */
    val severe: Boolean = false,
)

/** One incompatible mod finding. */
data class ModFinding(val name: String, val reason: String)

/**
 * The questions a launch asks while it runs. All suspend: the engine is mid-flow
 * and must not block a thread waiting for a screen.
 */
interface UiPort {
    /** False cancels the launch. */
    suspend fun confirmPreflight(warnings: List<PreflightWarning>): Boolean

    /** Null means the user cancelled. */
    suspend fun chooseRenderer(current: String, candidates: List<String>): String?

    suspend fun confirmMore(warnings: List<PreflightWarning>): Boolean

    /** False cancels the launch. */
    suspend fun confirmMods(findings: List<ModFinding>): Boolean

    suspend fun requestRelogin(accountId: String)

    /** The game has been up without drawing. True keeps waiting. */
    suspend fun askKeepWaiting(waitedSeconds: Int): Boolean
}

/**
 * What the launch reports while it works, including the downloader's byte counts.
 */
interface ProgressPort {
    fun phase(text: EngineText, vararg args: Any)

    fun message(text: EngineText, vararg args: Any)

    fun progress(fraction: Float?)

    fun bytes(done: Long, total: Long)

    fun step(name: String, done: Long, total: Long)
}
