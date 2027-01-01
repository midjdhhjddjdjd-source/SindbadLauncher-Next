/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 *
 * Rules taken from Zalith Launcher 2 (GPL-3.0), game/launch/LaunchArgs.kt and
 * game/launch/Launcher.kt.
 */

package com.sindbad.engine.args

/**
 * Checks a finished argument array before it reaches a JVM.
 *
 * The engine does not assemble arguments: Rust does, and the plan carries the result.
 * What the engine can still do is refuse an array that is obviously not launchable,
 * which turns a mysterious JVM exit into one line naming what is missing.
 */
object ArgumentCheck {

    /** The placeholder set a manifest uses. Rust substitutes all of them; none may survive. */
    val PLACEHOLDERS = listOf(
        "auth_player_name", "auth_uuid", "auth_access_token", "auth_session", "auth_xuid",
        "user_type", "user_properties",
        "version_name", "game_directory", "assets_root", "game_assets", "assets_index_name",
        "natives_directory", "library_directory", "classpath", "classpath_separator",
        "launcher_name", "launcher_version", "resolution_width", "resolution_height",
    )

    /**
     * System properties a launch cannot work without. They come from the plan, not from
     * the manifest, and a missing one fails late and confusingly: `org.lwjgl.librarypath`
     * in particular turns into "no lwjgl in java.library.path" three layers down.
     */
    val REQUIRED_PROPERTIES = listOf(
        "java.home",
        "user.home",
        "org.lwjgl.librarypath",
        "pojav.path.minecraft",
        "log4j2.formatMsgNoLookups",
    )

    const val DEFAULT_MAIN_CLASS = "net.minecraft.client.main.Main"

    sealed interface Result {
        data object Ready : Result

        data class UnresolvedPlaceholders(val names: List<String>) : Result

        data class MissingProperties(val names: List<String>) : Result

        data object NoClasspath : Result

        data class NoMainClass(val expected: String) : Result
    }

    fun check(args: List<String>, mainClass: String = DEFAULT_MAIN_CLASS): Result {
        val unresolved = args.flatMap { arg ->
            PLACEHOLDER_PATTERN.findAll(arg).map { it.groupValues[1] }.toList()
        }.distinct()
        if (unresolved.isNotEmpty()) return Result.UnresolvedPlaceholders(unresolved)

        val properties = args.filter { it.startsWith("-D") }.map { it.removePrefix("-D").substringBefore('=') }.toSet()
        val missing = REQUIRED_PROPERTIES.filterNot { it in properties }
        if (missing.isNotEmpty()) return Result.MissingProperties(missing)

        val hasClasspath = args.any { it == "-cp" || it == "-classpath" || it.startsWith("-Djava.class.path=") }
        if (!hasClasspath) return Result.NoClasspath

        if (mainClass !in args) return Result.NoMainClass(mainClass)

        return Result.Ready
    }

    /**
     * The array as it may be logged. The value after `--accessToken` is masked, and so is
     * any `-Dauth_access_token=` form, because both end up in a shared log file.
     */
    fun redacted(args: List<String>): List<String> {
        val out = ArrayList<String>(args.size)
        var i = 0
        while (i < args.size) {
            val arg = args[i]
            out += arg
            if (arg == "--accessToken" && i + 1 < args.size) {
                out += MASK
                i += 2
                continue
            }
            if (arg.startsWith("--accessToken=") || arg.startsWith("-Dauth_access_token=")) {
                out[out.lastIndex] = arg.substringBefore('=') + "=" + MASK
            }
            i++
        }
        return out
    }

    const val MASK = "********************"

    private val PLACEHOLDER_PATTERN = Regex("\\$\\{([a-z_]+)}")
}
