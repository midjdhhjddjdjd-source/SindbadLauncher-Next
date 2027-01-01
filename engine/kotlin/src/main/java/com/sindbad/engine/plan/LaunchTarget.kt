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
 * What to launch. Read-only: the engine never writes to it, and nothing a launch
 * learns goes back onto it.
 *
 * Every path arrives as a value. Nothing here is derived from a name, and
 * [versionDirName] is a folder name rather than display text.
 */
data class LaunchTarget(
    val versionDirName: String,
    val gameHome: String,
    val versionsHome: String,
    val versionPath: String,
    val versionJsonPath: String,
    val launcherVersionPath: String,
    val clientJar: String,
    val versionType: VersionType,
    val settings: LaunchSettings,
    val quickPlay: QuickPlay?,
) {
    enum class VersionType { RELEASE, SNAPSHOT, OLD, UNKNOWN }

    /**
     * How options.txt is forced before the game starts. This is not the renderer
     * choice, which is [LaunchSettings.renderer]: the old tree keeps them apart and so
     * does this contract.
     */
    enum class GraphicsApi {
        DEFAULT, OPENGL, DEFAULT_OPENGL, VULKAN, AUTO;

        companion object {
            fun parse(raw: String): GraphicsApi? = when (raw.lowercase()) {
                "default" -> DEFAULT
                "opengl" -> OPENGL
                "default_opengl" -> DEFAULT_OPENGL
                "vulkan" -> VULKAN
                "auto" -> AUTO
                else -> null
            }
        }
    }

    data class QuickPlay(val mode: String, val target: String)

    companion object {
        internal fun parse(reader: Reader): LaunchTarget = LaunchTarget(
            versionDirName = reader.string("version_dir_name"),
            gameHome = reader.string("game_home"),
            versionsHome = reader.string("versions_home"),
            versionPath = reader.string("version_path"),
            versionJsonPath = reader.string("version_json_path"),
            launcherVersionPath = reader.string("launcher_version_path"),
            clientJar = reader.string("client_jar"),
            versionType = when (reader.string("version_type").lowercase()) {
                "release" -> VersionType.RELEASE
                "snapshot" -> VersionType.SNAPSHOT
                "old" -> VersionType.OLD
                "unknown" -> VersionType.UNKNOWN
                else -> throw PlanException(
                    "field 'target.version_type' must be release, snapshot, old or unknown"
                )
            },
            settings = LaunchSettings.parse(reader.obj("settings")),
            quickPlay = reader.objOrNull("quick_play")?.let {
                QuickPlay(mode = it.string("mode"), target = it.string("target"))
            },
        )
    }
}

/** Persisted per-instance settings: what the user chose, not what a launch saw. */
private const val MIN_RATIO = 25
private const val MAX_RATIO = 300

data class LaunchSettings(
    val renderer: String,
    val driver: String,
    val graphicsApi: LaunchTarget.GraphicsApi,
    val javaRuntime: String,
    val jvmArgs: String,
    val gameArgs: String,
    val ramMb: Int,
    /** Percent of the real screen: 25 to 300, and it may upscale. Never 0. */
    val resolutionRatio: Int,
    val resolutionRule: ResolutionRule,
    val customWidth: Int?,
    val customHeight: Int?,
    val isolation: Boolean,
    val skipIntegrityCheck: Boolean,
    val sfpewPluginLayer: Boolean,
    val sfpewRelaxedContext: Boolean,
    val zinkPreferSystemDriver: Boolean,
    val serverIp: String?,
    val customInfo: String,
    val controlLayout: String?,
) {
    enum class ResolutionRule { PERCENTAGE, CUSTOM }

    companion object {
        internal fun parse(reader: Reader): LaunchSettings {
            val api = reader.string("graphics_api")
            return LaunchSettings(
                renderer = reader.string("renderer"),
                driver = reader.string("driver"),
                graphicsApi = LaunchTarget.GraphicsApi.parse(api)
                    ?: throw PlanException("field 'settings.graphics_api' has an unknown value '$api'"),
                javaRuntime = reader.string("java_runtime"),
                jvmArgs = reader.string("jvm_args"),
                gameArgs = reader.string("game_args"),
                ramMb = reader.int("ram_mb").also {
                    if (it < 256) throw PlanException("field 'settings.ram_mb' must be at least 256, was $it")
                },
                resolutionRatio = reader.int("resolution_ratio").also { ratio ->
                    if (ratio < MIN_RATIO || ratio > MAX_RATIO) {
                        throw PlanException(
                            "field 'settings.resolution_ratio' must be $MIN_RATIO to $MAX_RATIO, was $ratio" +
                                if (ratio == 0) " (0 means unset in storage and must be resolved before the plan)" else ""
                        )
                    }
                },
                resolutionRule = when (val rule = reader.string("resolution_rule").lowercase()) {
                    "percentage" -> ResolutionRule.PERCENTAGE
                    "custom" -> ResolutionRule.CUSTOM
                    else -> throw PlanException("field 'settings.resolution_rule' must be percentage or custom, was '$rule'")
                },
                customWidth = reader.intOrNull("custom_width"),
                customHeight = reader.intOrNull("custom_height"),
                isolation = reader.bool("isolation"),
                skipIntegrityCheck = reader.bool("skip_integrity_check"),
                sfpewPluginLayer = reader.bool("sfpew_plugin_layer"),
                sfpewRelaxedContext = reader.bool("sfpew_relaxed_context"),
                zinkPreferSystemDriver = reader.bool("zink_prefer_system_driver"),
                serverIp = reader.stringOrNull("server_ip"),
                customInfo = reader.string("custom_info"),
                controlLayout = reader.stringOrNull("control_layout"),
            )
        }
    }
}
