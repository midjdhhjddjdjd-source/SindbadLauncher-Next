/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine.plan

/**
 * The one contract between the Rust core and this engine.
 *
 * Rust fills every field except the environment keys named in
 * [Exec.runtimeBoundEnv], which are process handles that only the host can bind at
 * exec time. The engine adds nothing and infers nothing: if a value is not here,
 * that is a bug in the plan.
 */
data class LaunchPlan(
    val launchId: String,
    val target: Target,
    val java: Java,
    val files: Files,
    val renderer: Renderer,
    val derived: Derived,
    val account: Account,
    val exec: Exec,
) {
    /** Identity echo, so a plan and a log line can be matched to an instance. */
    data class Target(val versionDirName: String, val gameHome: String)

    data class Java(
        val home: String,
        val runtimeName: String,
        val isJdk8: Boolean,
        val arch: String,
        /**
         * The runtime's library directory, resolved by Rust from the pack layout. The
         * loader searches it before any runtime library is opened; the engine does not
         * join `lib` onto the runtime root itself.
         */
        val libDir: String,
        val classpath: List<String>,
        val jnaLibraryPath: String?,
        /**
         * The runtime libraries to load, in order, as absolute paths. Rust resolves
         * them from the runtime's own layout and the device's bitness; the engine
         * does not derive a lib directory from an arch name.
         */
        val dlopenLibraries: List<String>,
        /** Directories to sweep for further shared libraries, after the list above. */
        val dlopenAllUnder: List<String>,
    )

    data class Files(
        /** The resolved manifest, inheritance merged and `inheritsFrom` stripped. */
        val mergedManifestJson: String,
        val assetsDir: String?,
        val nativesDir: String,
        val lwjglNativesDir: String,
        val lwjglVersion: String,
        val resolvConf: String?,
    )

    data class Renderer(
        val id: String,
        val pluginPath: String?,
        val eglLibrary: String?,
        val glLibrary: String?,
        val driver: String?,
    )

    /** Values computed per launch. Never written back onto the instance. */
    data class Derived(
        val offlineAccountLogin: Boolean,
        val enableTouchProxy: Boolean,
        val fpeEmulatorModDetected: Boolean,
        val useLocalLanguage: Boolean,
        val deviceTotalRamMb: Int?,
        val screenWidth: Int?,
        val screenHeight: Int?,
        /** The finished render surface. Rust applies the resolution rule; the engine does no arithmetic. */
        val renderWidth: Int,
        val renderHeight: Int,
        val hasVulkanBackend: Boolean?,
    )

    data class Account(
        val username: String,
        val uuid: String,
        /**
         * The session's access token, carried so a plan is the single place a launch's
         * arguments come from. Empty when the launch is offline, which [tokenSubstituted]
         * distinguishes from a token that was supposed to be there.
         */
        val accessToken: String,
        /** True when the access token is already inside [Exec.args]. Never a separate field. */
        val tokenSubstituted: Boolean,
    )

    data class Exec(
        /** The finished argument array, in order. The engine adds nothing. */
        val args: List<String>,
        /** The full environment, already resolved. PATH is a snapshot, not an inheritance. */
        val env: Map<String, String>,
        /**
         * Engine-side libraries loaded after the runtime's, in order: openal, and any
         * renderer library the renderer does not load itself.
         */
        val engineLibraries: List<String>,
        /** Keys the host must bind at exec time because their values are process handles. */
        val runtimeBoundEnv: List<String>,
        val cwd: String,
        val logPath: String,
        val markerDir: String,
        val launchRecordPath: String,
    )

    companion object {
        /** The schema this build understands. Any other value is a refusal. */
        const val SCHEMA_VERSION = 1

        private val KNOWN_RUNTIME_BOUND_KEYS = setOf("DALVIK_JAVAVM", "DALVIK_APPLICATION")

        /**
         * Parses and validates a plan.
         *
         * Returns [PlanParseResult.Rejected] rather than throwing: a refusal is an
         * ordinary outcome the host shows to the user, not an error to swallow.
         */
        fun parse(map: Map<String, Any?>): PlanParseResult {
            val reader = Reader(map)
            val foundSchema = runCatching { reader.intOrNull("schema_version") }.getOrNull()
            if (foundSchema == null) {
                return PlanParseResult.Rejected(
                    expectedSchema = SCHEMA_VERSION,
                    foundSchema = null,
                    reason = "missing field 'schema_version'",
                )
            }
            if (foundSchema != SCHEMA_VERSION) {
                return PlanParseResult.Rejected(
                    expectedSchema = SCHEMA_VERSION,
                    foundSchema = foundSchema,
                    reason = "schema version $foundSchema is not the $SCHEMA_VERSION this build understands",
                )
            }
            return try {
                PlanParseResult.Ok(parseBody(reader))
            } catch (e: PlanException) {
                PlanParseResult.Rejected(SCHEMA_VERSION, foundSchema, e.message ?: "unreadable plan")
            }
        }

        private fun parseBody(reader: Reader): LaunchPlan {
            val plan = LaunchPlan(
                launchId = reader.string("launch_id"),
                target = reader.obj("target").let {
                    Target(versionDirName = it.string("version_dir_name"), gameHome = it.string("game_home"))
                },
                java = reader.obj("java").let {
                    Java(
                        home = it.string("home"),
                        runtimeName = it.string("runtime_name"),
                        isJdk8 = it.bool("is_jdk8"),
                        arch = it.string("arch"),
                        libDir = it.string("lib_dir"),
                        classpath = if (it.has("classpath")) it.strings("classpath") else emptyList(),
                        jnaLibraryPath = it.stringOrNull("jna_library_path"),
                        dlopenLibraries = it.strings("dlopen_libraries").also { libs ->
                            if (libs.isEmpty()) {
                                throw PlanException(
                                    "field 'java.dlopen_libraries' is empty; the runtime would not load"
                                )
                            }
                        },
                        dlopenAllUnder = if (it.has("dlopen_all_under")) it.strings("dlopen_all_under") else emptyList(),
                    )
                },
                files = reader.obj("files").let {
                    val lwjgl = it.string("lwjgl_version")
                    if (lwjgl != "3.3.3" && lwjgl != "3.4.3") {
                        throw PlanException("field 'files.lwjgl_version' must be 3.3.3 or 3.4.3, was '$lwjgl'")
                    }
                    Files(
                        mergedManifestJson = it.string("merged_manifest_json"),
                        assetsDir = it.stringOrNull("assets_dir"),
                        nativesDir = it.string("natives_dir"),
                        lwjglNativesDir = it.string("lwjgl_natives_dir"),
                        lwjglVersion = lwjgl,
                        resolvConf = it.stringOrNull("resolv_conf"),
                    )
                },
                renderer = reader.obj("renderer").let {
                    Renderer(
                        id = it.string("id"),
                        pluginPath = it.stringOrNull("plugin_path"),
                        eglLibrary = it.stringOrNull("egl_library"),
                        glLibrary = it.stringOrNull("gl_library"),
                        driver = it.stringOrNull("driver"),
                    )
                },
                derived = reader.obj("derived").let {
                    Derived(
                        offlineAccountLogin = it.bool("offline_account_login"),
                        enableTouchProxy = it.bool("enable_touch_proxy"),
                        fpeEmulatorModDetected = it.bool("fpe_emulator_mod_detected"),
                        useLocalLanguage = it.bool("use_local_language"),
                        deviceTotalRamMb = it.intOrNull("device_total_ram_mb"),
                        screenWidth = it.intOrNull("screen_width"),
                        screenHeight = it.intOrNull("screen_height"),
                        renderWidth = it.int("render_width").also { w ->
                            if (w < 1) throw PlanException("field 'derived.render_width' must be at least 1, was $w")
                        },
                        renderHeight = it.int("render_height").also { h ->
                            if (h < 1) throw PlanException("field 'derived.render_height' must be at least 1, was $h")
                        },
                        hasVulkanBackend = it.booleanOrNull("has_vulkan_backend"),
                    )
                },
                account = reader.obj("account").let {
                    Account(
                        username = it.string("username"),
                        uuid = it.string("uuid"),
                        accessToken = it.string("access_token"),
                        tokenSubstituted = it.bool("token_substituted"),
                    )
                },
                exec = reader.obj("exec").let {
                    val env = it.stringMap("env")
                    val bound = it.strings("runtime_bound_env")
                    bound.forEach { key ->
                        if (key !in KNOWN_RUNTIME_BOUND_KEYS) {
                            throw PlanException(
                                "field 'exec.runtime_bound_env' names '$key', which this engine cannot bind"
                            )
                        }
                        if (env.containsKey(key)) {
                            throw PlanException(
                                "field 'exec.env.$key' is also in runtime_bound_env; one value, one source"
                            )
                        }
                    }
                    Exec(
                        engineLibraries = if (it.has("engine_libraries")) it.strings("engine_libraries") else emptyList(),
                        args = it.strings("args"),
                        env = env,
                        runtimeBoundEnv = bound,
                        cwd = it.string("cwd"),
                        logPath = it.string("log_path"),
                        markerDir = it.string("marker_dir"),
                        launchRecordPath = it.string("launch_record_path"),
                    )
                },
            )
            if (plan.exec.args.isEmpty()) {
                throw PlanException("field 'exec.args' is empty; the engine will not start a JVM with no arguments")
            }
            if (!plan.account.tokenSubstituted) {
                throw PlanException(
                    "field 'account.token_substituted' is false; the plan must carry the finished argument array"
                )
            }
            // A substituted token with no token is the "0" bug in a new shape: the plan
            // says the token is in the arguments and there is none to put there.
            if (plan.account.accessToken.isEmpty() && !plan.derived.offlineAccountLogin) {
                throw PlanException(
                    "field 'account.access_token' is empty on a signed-in plan; the arguments would carry no token"
                )
            }
            return plan
        }
    }
}

sealed interface PlanParseResult {
    data class Ok(val plan: LaunchPlan) : PlanParseResult

    /** A refusal. The host shows [reason]; the engine does not start anything. */
    data class Rejected(
        val expectedSchema: Int,
        val foundSchema: Int?,
        val reason: String,
    ) : PlanParseResult
}
