package com.sindbad.launcher.next.core

/**
 * The only door between the UI and the Rust core.
 *
 * Every call takes and returns JSON. That keeps the JNI surface to strings and
 * numbers, and it means the same functions are unit-tested in the Rust crate
 * (`cargo test`) without a device in the loop.
 */
object RustCore {

    /** Non-null when the native library could not be loaded, for the UI to show. */
    val loadError: String? = try {
        System.loadLibrary("sindbad_core")
        null
    } catch (error: Throwable) {
        error.message ?: error.toString()
    }

    external fun nativeVersionList(manifestJson: String, filterJson: String): String

    external fun nativeInstallPlan(versionJson: String, requestJson: String, assetIndexJson: String): String

    /**
     * The loader install plan: the same DownloadPlan the vanilla install returns, plus the
     * merged version's id, directory, main class and library count. One string in, one out;
     * the app has already fetched the profile and the parent version.
     */
    external fun nativeLoaderInstallPlan(requestJson: String): String

    external fun nativeLaunchPlan(versionJson: String, contextJson: String): String

    /**
     * The loader install: the loader's profile and the installed base version in,
     * the same download plan shape out. Declared here because the contract is
     * fixed; nothing calls it until the build side's worked example lands, so a
     * build that does not yet export the symbol is unaffected.
     */
    external fun nativeLoaderInstallPlan(requestJson: String): String

    external fun nativeSessionBegin(planJson: String): String

    external fun nativeSessionAddBytes(session: Long, taskId: String, bytes: Long): String

    external fun nativeSessionSetSize(session: Long, taskId: String, size: Long): String

    external fun nativeSessionFinish(session: Long, taskId: String): String

    external fun nativeSessionFail(session: Long, taskId: String, message: String): String

    external fun nativeSessionProgress(session: Long): String

    external fun nativeSessionEnd(session: Long)

    external fun nativeInstanceCreate(
        root: String,
        name: String,
        versionId: String,
        totalRamMb: Long,
        now: String,
    ): String

    external fun nativeInstanceList(root: String): String

    external fun nativeInstanceSize(root: String, id: String): String

    /** The launcher-wide defaults, with the weak-device profile applied once. */
    external fun nativeGlobalDefaults(root: String, totalRamMb: Long): String

    /** Stores a value the person chose; every later launch reads it. */
    external fun nativeGlobalDefaultsSave(root: String, defaultsJson: String): String

    external fun nativeInstanceGet(root: String, id: String): String

    external fun nativeInstanceSave(root: String, id: String, configJson: String): String

    external fun nativeInstanceRename(root: String, id: String, newName: String): String

    external fun nativeInstanceDelete(root: String, id: String): String

    external fun nativeInstanceMarkPlayed(root: String, id: String, now: String): String

    external fun nativeInstanceApplyGraphics(
        root: String,
        id: String,
        setting: String,
        clientDeclaresKey: Boolean,
    ): String

    /** The renderers this build knows, each with the graphics values it can present. */
    external fun nativeRenderers(): String

    external fun nativeVerifyFile(path: String, expectedSha1: String): String

    external fun nativeFormatBytes(bytes: Long): String

    external fun nativeLaunchTarget(
        instanceRoot: String,
        versionType: String,
        globalRatio: Long,
    ): String

    external fun nativeRuntimeSeal(runtimesRoot: String, id: String, specJson: String): String

    external fun nativeRuntimeList(runtimesRoot: String): String

    /** The plan reply, unchanged, so the executor can parse it once itself. */
    external fun nativeLaunchPlanForDevice(
        targetJson: String,
        inputsJson: String,
        versionJson: String,
    ): String
}
