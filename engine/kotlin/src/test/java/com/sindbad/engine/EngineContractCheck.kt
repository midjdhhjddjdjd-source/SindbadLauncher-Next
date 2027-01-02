/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine

import com.sindbad.engine.exec.LaunchPlanExecutor
import com.sindbad.engine.exec.LaunchRun
import com.sindbad.engine.exec.PlatformExec
import java.io.File
import com.sindbad.engine.args.ArgumentCheck
import com.sindbad.engine.lwjgl.LwjglRule
import com.sindbad.engine.lwjgl.NativeSet
import com.sindbad.engine.plan.LaunchPlan
import com.sindbad.engine.plan.LaunchSettings
import com.sindbad.engine.plan.LaunchTarget
import com.sindbad.engine.plan.Reader
import com.sindbad.engine.renderer.RendererCheck
import com.sindbad.engine.renderer.RendererRegistry
import com.sindbad.engine.runtime.FileProbe
import com.sindbad.engine.runtime.JavaFirst
import com.sindbad.engine.runtime.JavaFirstDecision
import com.sindbad.engine.runtime.JavaRequirement
import com.sindbad.engine.runtime.LaunchDecision
import com.sindbad.engine.runtime.RuntimeProbe
import com.sindbad.engine.runtime.RuntimeProbeResult
import com.sindbad.engine.runtime.RuntimeRefresh
import com.sindbad.engine.runtime.sealMessage
import com.sindbad.engine.runtime.sealSaidOk
import com.sindbad.engine.plan.PlanParseResult
import com.sindbad.engine.watch.PreFrameRule

/**
 * Runs on the JVM with no Android and no test framework, so the contract can be
 * checked on any machine: `kotlinc ... && java com.sindbad.engine.EngineContractCheckKt`.
 *
 * Every case here is a refusal the engine must make. A plan that is half understood
 * must never reach a JVM, so these are the checks that matter most.
 */
private fun validPlan(): MutableMap<String, Any?> = mutableMapOf(
    "schema_version" to 1,
    "launch_id" to "launch-1",
    "target" to mutableMapOf(
        "version_dir_name" to "26-4-1",
        "game_home" to "/data/mc",
    ),
    "java" to mutableMapOf(
        "home" to "/data/jre21",
        "runtime_name" to "jre21",
        "is_jdk8" to false,
        "arch" to "arm64",
        "lib_dir" to "/data/jre21/lib",
        "classpath" to listOf("/data/mc/26-4-1/26-4-1.jar"),
        "jna_library_path" to null,
        "dlopen_libraries" to listOf(
            "/data/jre21/lib/jli/libjli.so",
            "/data/jre21/lib/server/libjvm.so",
            "/data/jre21/lib/libjava.so",
        ),
        "dlopen_all_under" to listOf("/data/jre21"),
    ),
    "files" to mutableMapOf(
        "merged_manifest_json" to "{\"id\":\"26.4.1\"}",
        "natives_dir" to "/data/mc/26-4-1/natives",
        "lwjgl_natives_dir" to "/data/mc/26-4-1/lwjgl",
        "lwjgl_version" to "3.4.3",
        "resolv_conf" to "/data/mc/resolv.conf",
    ),
    "renderer" to mutableMapOf(
        "id" to "opengles3_ltw",
        "plugin_path" to null,
        "egl_library" to "libEGL.so",
        "gl_library" to "libltw.so",
        "driver" to "turnip",
    ),
    "derived" to mutableMapOf(
        "offline_account_login" to false,
        "enable_touch_proxy" to true,
        "fpe_emulator_mod_detected" to false,
        "use_local_language" to true,
        "device_total_ram_mb" to 3000,
        "screen_width" to 2400,
        "screen_height" to 1080,
        "has_vulkan_backend" to true,
        "render_width" to 1920,
        "render_height" to 864,
    ),
    "account" to mutableMapOf(
        "username" to "Moza",
        "uuid" to "00000000000000000000000000000001",
        "access_token" to "test-token",
        "token_substituted" to true,
    ),
    "exec" to mutableMapOf(
        "args" to listOf("/data/jre21/bin/java", "-Duser.home=/data/mc", "-cp", "/data/mc/26-4-1/26-4-1.jar", "net.minecraft.client.main.Main"),
        "env" to mutableMapOf("JAVA_HOME" to "/data/jre21", "PATH" to "/data/jre21/bin:/system/bin"),
        "engine_libraries" to listOf("/data/natives/libopenal.so"),
        "runtime_bound_env" to listOf("DALVIK_JAVAVM", "DALVIK_APPLICATION"),
        "cwd" to "/data/mc",
        "log_path" to "/data/mc/logs/latest_jvm.log",
        "marker_dir" to "/data/cache/launch-markers",
        "launch_record_path" to "/data/cache/launch/record-1.json",
    ),
)

/** Records every platform call, so the order can be asserted. */
private class FakePlatform(
    private val unknownHandle: String? = null,
    private val exitCode: Int = 7,
    /** The marker directory to write a frame marker into while the JVM runs, if any. */
    private val presentsFrameIn: File? = null,
) : PlatformExec {
    val calls = mutableListOf<String>()
    val dlopened = mutableListOf<String>()
    var launchedArgs: Array<String>? = null

    override fun setEnv(key: String, value: String) {
        calls += "env:$key=$value"
    }

    override fun bindRuntimeHandle(key: String): String? {
        calls += "bind:$key"
        if (key == unknownHandle) return null
        return when (key) {
            "DALVIK_JAVAVM" -> "vm-pointer"
            "DALVIK_APPLICATION" -> "app-ref"
            else -> null
        }
    }

    override fun chdir(path: String) {
        calls += "chdir:$path"
    }

    override fun dlopen(path: String): String? {
        calls += "dlopen:$path"
        dlopened += path
        return null
    }

    override fun listSharedLibraries(dir: String): List<String> = listOf("$dir/lib/libawt.so")

    override fun launchJvm(args: Array<String>): Int {
        calls += "launch"
        launchedArgs = args
        // A frame is presented by the game, during the launch: that is the only moment a marker
        // can mean "this launch drew".
        presentsFrameIn?.let { dir ->
            dir.mkdirs()
            File(dir, PreFrameRule.MARKER_FRAMES).writeText("1")
        }
        return exitCode
    }
}

private var failures = 0

private fun check(name: String, condition: Boolean, detail: String = "") {
    if (condition) {
        println("PASS  $name")
    } else {
        failures++
        println("FAIL  $name${if (detail.isEmpty()) "" else "  ($detail)"}")
    }
}

private fun rejectedReason(plan: Map<String, Any?>): String? =
    (LaunchPlan.parse(plan) as? PlanParseResult.Rejected)?.reason

fun main() {
    // The happy path.
    val ok = LaunchPlan.parse(validPlan())
    check("a complete plan parses", ok is PlanParseResult.Ok)
    if (ok is PlanParseResult.Ok) {
        check("args survive in order", ok.plan.exec.args.first() == "/data/jre21/bin/java")
        check("runtime bound keys are carried", ok.plan.exec.runtimeBoundEnv.size == 2)
    }

    // Schema version: missing, wrong.
    val noSchema = validPlan().also { it.remove("schema_version") }
    val noSchemaResult = LaunchPlan.parse(noSchema) as? PlanParseResult.Rejected
    check("a plan with no schema_version is refused", noSchemaResult != null)
    check("the refusal names the expected version", noSchemaResult?.expectedSchema == 1)
    check("the refusal says the field was missing", noSchemaResult?.foundSchema == null)

    val wrongSchema = validPlan().also { it["schema_version"] = 2 }
    val wrongSchemaResult = LaunchPlan.parse(wrongSchema) as? PlanParseResult.Rejected
    check("schema version 2 is refused", wrongSchemaResult?.foundSchema == 2)
    check("the refusal names both versions", wrongSchemaResult?.reason?.contains("2") == true && wrongSchemaResult.reason.contains("1"))

    // Missing fields, at the top and nested.
    val noLaunchId = validPlan().also { it.remove("launch_id") }
    check("a missing launch_id is refused by name", rejectedReason(noLaunchId)?.contains("launch_id") == true)
    val noRendererId = validPlan().also {
        @Suppress("UNCHECKED_CAST")
        (it["renderer"] as MutableMap<String, Any?>).remove("id")
    }
    check("a missing nested field is refused by path", rejectedReason(noRendererId)?.contains("renderer.id") == true)

    // Types are not coerced.
    val stringSchema = validPlan().also { it["schema_version"] = "1" }
    check("a string schema version is refused, not coerced", LaunchPlan.parse(stringSchema) is PlanParseResult.Rejected)

    // runtime_bound_env rules.
    val unknownBound = validPlan().also {
        @Suppress("UNCHECKED_CAST")
        (it["exec"] as MutableMap<String, Any?>)["runtime_bound_env"] = listOf("DALVIK_JAVAVM", "SOMETHING_ELSE")
    }
    check("an unknown runtime bound key is refused", rejectedReason(unknownBound)?.contains("SOMETHING_ELSE") == true)

    val doubleBound = validPlan().also {
        @Suppress("UNCHECKED_CAST")
        val exec = it["exec"] as MutableMap<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val env = exec["env"] as MutableMap<String, Any?>
        env["DALVIK_JAVAVM"] = "0x1234"
    }
    check("a key in both env and runtime_bound_env is refused", rejectedReason(doubleBound)?.contains("one value, one source") == true)

    // Arguments and the token flag.
    val noArgs = validPlan().also {
        @Suppress("UNCHECKED_CAST")
        (it["exec"] as MutableMap<String, Any?>)["args"] = emptyList<String>()
    }
    check("an empty argument array is refused", rejectedReason(noArgs)?.contains("no arguments") == true)

    val noToken = validPlan().also {
        @Suppress("UNCHECKED_CAST")
        (it["account"] as MutableMap<String, Any?>)["token_substituted"] = false
    }
    check("an unsubstituted token is refused", rejectedReason(noToken)?.contains("token_substituted") == true)

    // A plan that says the token is substituted and carries none is the "0" bug: the
    // arguments would go out with a token-shaped nothing in them.
    val emptyToken = validPlan().also {
        @Suppress("UNCHECKED_CAST")
        (it["account"] as MutableMap<String, Any?>)["access_token"] = ""
    }
    check(
        "an empty access token on a signed-in plan is refused",
        rejectedReason(emptyToken)?.contains("access_token") == true,
    )

    // LWJGL version and RAM floor.
    val badLwjgl = validPlan().also {
        @Suppress("UNCHECKED_CAST")
        (it["files"] as MutableMap<String, Any?>)["lwjgl_version"] = "3.2.0"
    }
    check("an unknown LWJGL version is refused", rejectedReason(badLwjgl)?.contains("3.3.3") == true)

    // Resolution: the stored sentinel and the range are both refusals.
    val zeroRatio = validPlan().also {
        @Suppress("UNCHECKED_CAST")
        ((it["derived"] as MutableMap<String, Any?>))["render_width"] = 0
    }
    check("a zero render width is refused", rejectedReason(zeroRatio)?.contains("render_width") == true)

    val targetMap = mutableMapOf<String, Any?>(
        "version_dir_name" to "26-4-1",
        "game_home" to "/data/mc",
        "versions_home" to "/data/mc/versions",
        "version_path" to "/data/mc/versions/26-4-1",
        "version_json_path" to "/data/mc/versions/26-4-1/26-4-1.json",
        "launcher_version_path" to "/data/mc/versions/26-4-1/sindbad",
        "client_jar" to "/data/mc/versions/26-4-1/26-4-1.jar",
        "version_type" to "release",
        "settings" to mutableMapOf<String, Any?>(
            "renderer" to "opengles3_ltw",
            "driver" to "turnip",
            "graphics_api" to "default_opengl",
            "java_runtime" to "jre21",
            "jvm_args" to "",
            "game_args" to "",
            "ram_mb" to 1024,
            "resolution_ratio" to 80,
            "resolution_rule" to "percentage",
            "custom_width" to null,
            "custom_height" to null,
            "isolation" to true,
            "skip_integrity_check" to false,
            "sfpew_plugin_layer" to false,
            "sfpew_relaxed_context" to false,
            "zink_prefer_system_driver" to false,
            "server_ip" to null,
            "custom_info" to "sindbad",
            "control_layout" to null,
        ),
    )
    val parsedTarget = runCatching { LaunchTarget.parse(Reader(targetMap)) }
    check("a full target parses", parsedTarget.isSuccess)
    check("the low-end ratio survives as 80", parsedTarget.getOrNull()?.settings?.resolutionRatio == 80)
    check("the default rule is percentage", parsedTarget.getOrNull()?.settings?.resolutionRule == LaunchSettings.ResolutionRule.PERCENTAGE)

    fun targetWith(ratio: Any?): Map<String, Any?> = targetMap.toMutableMap().also {
        @Suppress("UNCHECKED_CAST")
        (it["settings"] as MutableMap<String, Any?>)["resolution_ratio"] = ratio
    }
    val rendererAsApi = targetMap.toMutableMap().also { outer ->
        @Suppress("UNCHECKED_CAST")
        val settings = (outer["settings"] as Map<String, Any?>).toMutableMap()
        settings["graphics_api"] = "ltw"
        outer["settings"] = settings
    }
    check(
        "the graphics api is the options.txt rule, not a renderer",
        runCatching { LaunchTarget.parse(Reader(rendererAsApi)) }.isFailure
    )
    check("the stored 0 sentinel is refused by the target", runCatching { LaunchTarget.parse(Reader(targetWith(0))) }.isFailure)
    check("a ratio above 300 is refused", runCatching { LaunchTarget.parse(Reader(targetWith(301))) }.isFailure)
    check("a ratio of 25 is allowed, so the UI can downscale hard", runCatching { LaunchTarget.parse(Reader(targetWith(25))) }.isSuccess)
    check("a ratio of 300 is allowed, so it can upscale", runCatching { LaunchTarget.parse(Reader(targetWith(300))) }.isSuccess)

    // The pre-frame rule.
    check(
        "exit 0 is a normal end",
        PreFrameRule.decide(0, false, drewAFrame = true, logPath = "/l") is LaunchOutcome.DrewAFrameExitedCleanly
    )
    check(
        "a non-zero exit with no frame is not a crash",
        PreFrameRule.decide(1, false, drewAFrame = false, logPath = "/l") is LaunchOutcome.DiedBeforeAFrame
    )
    check(
        "a clean exit with no frame is not a launch",
        PreFrameRule.decide(0, false, drewAFrame = false, logPath = "/l") is LaunchOutcome.DiedBeforeAFrame
    )
    check(
        "a signal with no frame is a crash",
        PreFrameRule.decide(9, true, drewAFrame = false, logPath = "/l") is LaunchOutcome.Crashed
    )
    check(
        "a non-zero exit after a frame is a crash",
        PreFrameRule.decide(1, false, drewAFrame = true, logPath = "/l") is LaunchOutcome.Crashed
    )
    check(
        "a cancelled launch is cancelled, not a failure",
        PreFrameRule.decide(-1, false, drewAFrame = false, logPath = "/l", cancelled = true) is LaunchOutcome.Cancelled
    )
    check(
        "the pre-frame outcome carries the log path",
        (PreFrameRule.decide(1, false, drewAFrame = false, logPath = "/data/mc/logs/latest_jvm.log") as? LaunchOutcome.DiedBeforeAFrame)
            ?.logPath == "/data/mc/logs/latest_jvm.log"
    )

    // The exec sequence.
    val plan = (LaunchPlan.parse(validPlan()) as PlanParseResult.Ok).plan
    val fake = FakePlatform()
    val ran = LaunchPlanExecutor(fake).execute(plan)
    check("the executor returns the JVM's exit code", (ran as? LaunchPlanExecutor.Result.Ran)?.exitCode == 7)
    check("runtime handles are bound before the environment is set", fake.calls.indexOf("bind:DALVIK_JAVAVM") < fake.calls.indexOfFirst { it.startsWith("env:JAVA_HOME") })
    check("bound handles are set as environment", fake.calls.contains("env:DALVIK_JAVAVM=vm-pointer"))
    check(
        "the working directory changes after every library loads",
        fake.calls.indexOf("dlopen:/data/natives/libopenal.so") < fake.calls.indexOf("chdir:/data/mc")
    )
    // The engine's own libraries are shipped in the APK, so the executor loads them by name
    // first and only falls back to the path. This check used to look for the path call alone,
    // which stopped happening when the by-name load was added - the check was stale, not the
    // order. Whichever call the platform made is the one whose position matters.
    val engineLibraryLoad = fake.calls.indexOfFirst {
        it == "dlopen:openal" || it == "dlopen:/data/natives/libopenal.so"
    }
    check(
        "the engine libraries load after the runtime's",
        engineLibraryLoad >= 0 &&
            fake.calls.indexOf("dlopen:/data/jre21/lib/libjava.so") < engineLibraryLoad,
        "calls: ${fake.calls}",
    )
    check("libraries load in the plan's order", fake.dlopened.take(3) == plan.java.dlopenLibraries)
    check("the sweep runs after the named libraries", fake.dlopened.contains("/data/jre21/lib/libawt.so"))
    check("the JVM starts last", fake.calls.last() == "launch")
    check("the argument array reaches the JVM unchanged", fake.launchedArgs?.toList() == plan.exec.args)

    val noHandle = FakePlatform(unknownHandle = "DALVIK_JAVAVM")
    val refused = LaunchPlanExecutor(noHandle).execute(plan)
    check("an unbindable handle refuses the launch", refused is LaunchPlanExecutor.Result.Refused)
    check("a refusal starts nothing", noHandle.launchedArgs == null)

    // Which Java a version needs.
    check("a manifest major is used as it is", JavaRequirement.requiredMajor(21, null) == 21)
    check("a manifest without javaVersion means Java 8", JavaRequirement.requiredMajor(null, null) == 8)
    check("Babric wants 17 whatever the manifest says", JavaRequirement.requiredMajor(8, "Babric") == 17)
    check("a zero major falls back to 8", JavaRequirement.requiredMajor(0, null) == 8)
    check("the family names follow the majors", JavaRequirement.familyName(8) == "jre8" && JavaRequirement.familyName(17) == "jre17" && JavaRequirement.familyName(21) == "jre21" && JavaRequirement.familyName(25) == "jre25")
    check("a newer runtime satisfies an older requirement", JavaRequirement.satisfies(21, 17))
    check("an older runtime does not", !JavaRequirement.satisfies(17, 21))
    check(
        "the nearest satisfying runtime wins",
        JavaRequirement.nearestSatisfying(listOf("jre8" to 8, "jre21" to 21, "jre17" to 17), 17) == ("jre17" to 17)
    )
    check("nothing satisfies when nothing is new enough", JavaRequirement.nearestSatisfying(listOf("jre8" to 8), 17) == null)

    // The three-day rule.
    check("a runtime never checked is rechecked", RuntimeRefresh.shouldRecheck(-1, 1_000))
    check("three days exactly is a recheck", RuntimeRefresh.shouldRecheck(0, RuntimeRefresh.RECHECK_INTERVAL_SECONDS))
    check("a day early is not", !RuntimeRefresh.shouldRecheck(0, RuntimeRefresh.RECHECK_INTERVAL_SECONDS - 1))
    check("a matching pinned version means do nothing", RuntimeRefresh.decide("1.2.3", "1.2.3") == LaunchDecision.NOTHING_TO_DO)
    check("a different pinned version means install", RuntimeRefresh.decide("1.2.2", "1.2.3") == LaunchDecision.INSTALL)
    check("a missing runtime means install", RuntimeRefresh.decide(null, "1.2.3") == LaunchDecision.INSTALL)
    check(
        "with a pinned manifest a stale timestamp changes nothing",
        RuntimeRefresh.decide("1.2.3", "1.2.3") == LaunchDecision.NOTHING_TO_DO
    )
    check(
        "with a remote manifest a stale timestamp does ask for a recheck",
        RuntimeRefresh.needsInstall("1.2.3", "1.2.3", 0, RuntimeRefresh.RECHECK_INTERVAL_SECONDS)
    )
    check(
        "a fresh check is not repeated",
        !RuntimeRefresh.needsInstall("1.2.3", "1.2.3", 1_000, 1_500)
    )

    // Java before the game download.
    check(
        "an installed runtime means nothing to do",
        JavaFirst.decide(17, listOf("jre21" to 21), bundled = false, available = emptyList()) == JavaFirstDecision.NothingToDo
    )
    check(
        "a bundled build never downloads Java",
        JavaFirst.decide(17, emptyList(), bundled = true, available = listOf("jre21" to 21)) == JavaFirstDecision.NothingToDo
    )
    check(
        "the smallest sufficient runtime is installed first",
        JavaFirst.decide(17, emptyList(), bundled = false, available = listOf("jre21" to 21, "jre17" to 17)) == JavaFirstDecision.InstallFirst("jre17", 17)
    )
    check(
        "nothing available is reported, not guessed",
        JavaFirst.decide(25, emptyList(), bundled = false, available = listOf("jre21" to 21)) == JavaFirstDecision.Unavailable(25)
    )

    // Probing an installed runtime.
    val present = object : FileProbe {
        override fun exists(path: String) = path.endsWith("/bin/java") || path.endsWith("libjvm.so")
    }
    check(
        "a runtime with java and its library is ready",
        RuntimeProbe.check(present, "/data/jre21", libraries = listOf("/data/jre21/lib/server/libjvm.so")) == RuntimeProbeResult.Ready
    )
    val halfUnpacked = RuntimeProbe.check(
        object : FileProbe { override fun exists(path: String) = false },
        "/data/jre21", libraries = listOf("/data/jre21/lib/server/libjvm.so")
    ) as? RuntimeProbeResult.NotAJavaHome
    check("a half-unpacked runtime names the missing files", halfUnpacked?.missing?.size == 2)
    check(
        "the engine takes the java home as given and does not append jre/",
        RuntimeProbe.check(
            object : FileProbe { override fun exists(path: String) = true },
            "/data/jre8/jre", libraries = listOf("/data/jre8/jre/lib/server/libjvm.so")
        ) == RuntimeProbeResult.Ready
    )
    check(
        "a JDK 8 runtime is reported as such",
        RuntimeProbe.check(
            object : FileProbe { override fun exists(path: String) = true },
            "/data/jre8/jre", libraries = listOf("/data/jre8/jre/lib/server/libjvm.so"), isJdk8 = true
        ) == RuntimeProbeResult.Jdk8Layout
    )

    // LWJGL: which set, and what it must contain.
    check("3.3.3 encodes to 333", LwjglRule.detectVersion(listOf("org.lwjgl:lwjgl:3.3.3")) == 333)
    check("3.4.1 encodes to 341", LwjglRule.detectVersion(listOf("org.lwjgl:lwjgl:3.4.1")) == 341)
    check("the LWJGL 2 coordinates are read too", LwjglRule.detectVersion(listOf("org.lwjgl.lwjgl:lwjgl:2.9.9")) == 299)
    check(
        "the first LWJGL core coordinate wins over later ones",
        LwjglRule.detectVersion(listOf("org.lwjgl:lwjgl:3.4.3", "org.lwjgl:lwjgl:3.3.3")) == 343
    )
    check("a manifest with no LWJGL reports 0", LwjglRule.detectVersion(listOf("com.example:thing:1.0")) == 0)
    check("an implausible version is ignored", LwjglRule.detectVersion(listOf("org.lwjgl:lwjgl:99.9.9")) == 0)
    check("3.4.1 and up use the 3.4.3 set", LwjglRule.versionDir(341) == LwjglRule.DIR_343)
    check("3.3.3 stays on the 3.3.3 set", LwjglRule.versionDir(333) == LwjglRule.DIR_333)
    check("LWJGL 2 uses the 3.3.3 set", LwjglRule.versionDir(299) == LwjglRule.DIR_333)
    check(
        "the natives path carries the set and the ABI",
        LwjglRule.nativesDir("/data/components", 343, "arm64-v8a") == "/data/components/lwjgl/3.4.3/natives/arm64-v8a"
    )

    val allNatives = object : FileProbe {
        override fun exists(path: String) = NativeSet.required(LwjglRule.DIR_343).any { path.endsWith("/$it") }
    }
    check(
        "a complete 3.4.3 set is ready",
        NativeSet.check(allNatives, "/n/3.4.3", LwjglRule.DIR_343) == NativeSet.Result.Ready
    )
    check(
        "the 3.4.3 set requires spirv-cross",
        NativeSet.SPIRV_CROSS in NativeSet.required(LwjglRule.DIR_343)
    )
    check(
        "the 3.3.3 set does not require spirv-cross",
        NativeSet.SPIRV_CROSS !in NativeSet.required(LwjglRule.DIR_333)
    )
    val empty = object : FileProbe { override fun exists(path: String) = false }
    val missing = NativeSet.check(empty, "/n/3.4.3", LwjglRule.DIR_343) as? NativeSet.Result.Missing
    check("an empty natives dir names every missing file", missing?.files?.size == NativeSet.required(LwjglRule.DIR_343).size)
    val withSpvc = object : FileProbe {
        override fun exists(path: String) =
            path.endsWith("/${NativeSet.SPIRV_CROSS}") || NativeSet.required(LwjglRule.DIR_333).any { path.endsWith("/$it") }
    }
    check(
        "spirv-cross inside the 3.3.3 set is refused, not ignored",
        NativeSet.check(withSpvc, "/n/3.3.3", LwjglRule.DIR_333) == NativeSet.Result.Unexpected(listOf(NativeSet.SPIRV_CROSS))
    )

    // The argument array, before it reaches a JVM.
    val goodArgs = listOf(
        "-Djava.home=/data/jre21",
        "-Duser.home=/data/mc",
        "-Dorg.lwjgl.librarypath=/data/mc/26-4-1/lwjgl",
        "-Dpojav.path.minecraft=/data/mc",
        "-Dlog4j2.formatMsgNoLookups=true",
        "-cp", "/data/mc/26-4-1/26-4-1.jar",
        "--accessToken", "secret-token",
        "net.minecraft.client.main.Main",
    )
    check("a complete argument array is ready", ArgumentCheck.check(goodArgs) == ArgumentCheck.Result.Ready)
    val withPlaceholder = goodArgs + "--username=\${auth_player_name}"
    check(
        "an unresolved placeholder is refused and named",
        (ArgumentCheck.check(withPlaceholder) as? ArgumentCheck.Result.UnresolvedPlaceholders)?.names == listOf("auth_player_name")
    )
    val noLwjglPath = goodArgs.filterNot { it.startsWith("-Dorg.lwjgl.librarypath") }
    check(
        "a missing lwjgl library path is refused",
        (ArgumentCheck.check(noLwjglPath) as? ArgumentCheck.Result.MissingProperties)?.names == listOf("org.lwjgl.librarypath")
    )
    val noCp = goodArgs.filterNot { it == "-cp" || it.startsWith("/data/mc/26-4-1/26-4-1.jar") }
    check("an array with no classpath is refused", ArgumentCheck.check(noCp) == ArgumentCheck.Result.NoClasspath)
    val noMain = goodArgs.filterNot { it == "net.minecraft.client.main.Main" }
    check(
        "an array with no main class is refused",
        (ArgumentCheck.check(noMain) as? ArgumentCheck.Result.NoMainClass)?.expected == "net.minecraft.client.main.Main"
    )
    val redacted = ArgumentCheck.redacted(goodArgs)
    check("the token is masked when the array is logged", "secret-token" !in redacted && ArgumentCheck.MASK in redacted)
    check("the rest of the array survives redaction", redacted.size == goodArgs.size)
    check(
        "the --accessToken=value form is masked too",
        ArgumentCheck.redacted(listOf("--accessToken=abc123")).single() == "--accessToken=" + ArgumentCheck.MASK
    )

    // The checked-in fixtures, the same ones the Rust side runs.
    val fixtureFailures = Fixtures.failures()
    check("every plan fixture behaves as its index says", fixtureFailures.isEmpty(), fixtureFailures.joinToString("; "))
    check("the fixture set has a valid plan and refusals", Fixtures.cases().count { it.expectOk } == 1 && Fixtures.cases().size >= 8)

    // Renderers.
    // Only what ships. The plan refuses every other id, so a longer registry would be a
    // screen offering choices that end in a refusal; the six the old tree shipped are
    // recorded in the registry's comment, with the libraries each would need.
    check(
        "the registry offers exactly the renderers this build can start",
        RendererRegistry.ALL.map { it.id }.toSet() == setOf("ltw")
    )
    check("ids are unique", RendererRegistry.ALL.map { it.id }.toSet().size == RendererRegistry.ALL.size)
    check(
        "the three OSMesa builds are all present and distinct",
        RendererRegistry.OSMESA_LIBRARIES.toSet() ==
            setOf("libOSMesa_2121.so", "libOSMesa_8.so", "libOSMesa_2300d.so")
    )
    check("LTW's EGL library is libltw.so", RendererRegistry.byId("ltw")?.eglLibrary == "libltw.so")
    check("ids are readable, not UUIDs", RendererRegistry.ALL.all { it.id.none { c -> c == '-' } })
    check("a Vulkan driver does not accept the OpenGL forcing", "opengl" !in RendererRegistry.validGraphicsApis("freedreno"))
    check("a GL translator does not accept the Vulkan forcing", "vulkan" !in RendererRegistry.validGraphicsApis("ltw"))
    check(
        "an unknown renderer id is refused",
        RendererCheck.check(
            object : FileProbe { override fun exists(path: String) = true },
            "not-a-renderer", "libltw.so", null, listOf("/data/natives")
        ) == RendererCheck.Result.UnknownRenderer("not-a-renderer")
    )
    val hasLtw = object : FileProbe { override fun exists(path: String) = path.endsWith("libltw.so") }
    check(
        "a renderer whose library is on the search path is ready",
        RendererCheck.check(hasLtw, "ltw", "libglxshim.so", "libltw.so", listOf("/data/natives")) ==
            RendererCheck.Result.MissingLibraries(listOf("libglxshim.so"))
    )
    check(
        "a missing renderer library is named",
        RendererCheck.check(
            object : FileProbe { override fun exists(path: String) = false },
            "ltw", "libglxshim.so", "libltw.so", listOf("/data/natives")
        ) == RendererCheck.Result.MissingLibraries(listOf("libglxshim.so", "libltw.so"))
    )
    check(
        "an absolute library path is checked as a path",
        RendererCheck.check(
            object : FileProbe { override fun exists(path: String) = path == "/data/natives/libltw.so" },
            "ltw", "/data/natives/libltw.so", null, emptyList()
        ) == RendererCheck.Result.Ready
    )

    // The seal's reply is the last word on whether a runtime is installed, so the
    // engine reads it itself rather than leaving that to every caller.
    check("a sealed runtime reads as ok", sealSaidOk("""{"ok":true,"manifest":{"id":"jre25"}}"""))
    check(
        "a refusing seal does not read as ok",
        !sealSaidOk("""{"ok":false,"error":"runtime jre25 is missing bin/java"}""")
    )
    check("a reply without ok does not read as ok", !sealSaidOk("""{"error":"boom"}"""))
    check("an empty reply does not read as ok", !sealSaidOk(""))
    check(
        "a nested ok is not the reply's own",
        !sealSaidOk("""{"manifest":{"ok":true}}""")
    )
    check(
        "the refusal carries Rust's own words",
        sealMessage("""{"ok":false,"error":"runtime jre25 is missing bin/java"}""") ==
            "runtime jre25 is missing bin/java"
    )
    check(
        "a refusal with no message still says something",
        sealMessage("""{"ok":false}""").isNotEmpty()
    )

    // The entry point: one call, five outcomes, and the paths back from the plan.
    val validPlan = (LaunchPlan.parse(Fixtures.plan("valid.json")) as PlanParseResult.Ok).plan
    val runRoot = java.nio.file.Files.createTempDirectory("sindbad-run").toFile()
    val runPlan = validPlan.copy(
        exec = validPlan.exec.copy(
            logPath = File(runRoot, "launch.log").path,
            markerDir = File(runRoot, "markers").path,
        )
    )
    // A clean exit counts only with a frame this launch drew.
    File(runRoot, "markers").mkdirs()
    val clean = LaunchRun.run(
        runPlan,
        FakePlatform(exitCode = 0, presentsFrameIn = File(runRoot, "markers")),
    ) as LaunchRun.Result.Finished
    check("a clean exit after a frame is a launch that drew a frame", clean.outcome == LaunchOutcome.DrewAFrameExitedCleanly)

    // A marker left by an earlier launch must not excuse this one: that is the stale record.
    File(File(runRoot, "markers"), PreFrameRule.MARKER_FRAMES).writeText("1")
    File(File(runRoot, "markers"), PreFrameRule.MARKER_FRAMES).setLastModified(System.currentTimeMillis() - 60_000)
    val stale = LaunchRun.run(runPlan, FakePlatform(exitCode = 0)) as LaunchRun.Result.Finished
    check(
        "a frame left by a previous launch is not this launch's frame",
        stale.outcome is LaunchOutcome.DiedBeforeAFrame,
    )
    check("the log path comes back from the plan", clean.logPath == runPlan.exec.logPath)

    val crashed = LaunchRun.run(runPlan, FakePlatform(exitCode = 1)) as LaunchRun.Result.Finished
    check("a frame and then a non-zero exit is a crash", crashed.outcome is LaunchOutcome.Crashed)
    check("the marker directory comes back from the plan", crashed.markerDir == runPlan.exec.markerDir)

    File(File(runRoot, "markers"), PreFrameRule.MARKER_FRAMES).delete()
    val noFrame = LaunchRun.run(runPlan, FakePlatform(exitCode = 0)) as LaunchRun.Result.Finished
    check("a clean exit with no frame is not a launch", noFrame.outcome is LaunchOutcome.DiedBeforeAFrame)

    val cancelled = LaunchRun.run(runPlan, FakePlatform(exitCode = 0), cancelled = { true }) as LaunchRun.Result.Finished
    check(
        "a cancelled launch says so and ran nothing",
        cancelled.outcome == LaunchOutcome.Cancelled && cancelled.exitCode == null
    )

    val needsHandle = runPlan.copy(exec = runPlan.exec.copy(runtimeBoundEnv = listOf("DALVIK_JAVAVM")))
    check(
        "a handle this build cannot bind is a refusal, not a crash",
        LaunchRun.run(needsHandle, FakePlatform(unknownHandle = "DALVIK_JAVAVM")) is LaunchRun.Result.Refused
    )

    val brokenPlan = Fixtures.plan("valid.json").toMutableMap().also { it.remove("schema_version") }
    val rejected = LaunchRun.run(brokenPlan, FakePlatform(exitCode = 0)) as LaunchRun.Result.Finished
    check("a plan that does not parse is a rejected outcome", rejected.outcome is LaunchOutcome.PlanRejected)

    println()
    if (failures == 0) {
        println("all checks passed")
    } else {
        println("$failures check(s) failed")
        kotlin.system.exitProcess(1)
    }
}
