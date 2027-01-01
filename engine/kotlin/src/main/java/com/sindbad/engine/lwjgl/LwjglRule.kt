/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 *
 * Rules taken from Zalith Launcher 2 (GPL-3.0), game/launch/LaunchArgs.kt
 * (detectLwjglVersion, lwjglVersionDir) and game/launch/Launcher.kt
 * (initLwjglComponent).
 */

package com.sindbad.engine.lwjgl

/**
 * Which LWJGL a version wants, and where its natives live.
 *
 * The version comes from the version manifest's own library list, not from the game
 * version number: a 1.20.1 with a modern loader can want 3.4.3, and a 26.x always
 * does. Reading it from the manifest is the only way to be right for modded versions.
 */
object LwjglRule {
    /** Coordinates that declare the LWJGL core, in the order the manifest may use them. */
    private val CORE_COORDINATES = listOf("org.lwjgl.lwjgl:lwjgl:", "org.lwjgl:lwjgl:")

    /** Plausible encoded versions, 2.0.0 through 9.9.9. Anything else is a parse accident. */
    private const val MIN_VERSION = 200
    private const val MAX_VERSION = 999

    /** The two native sets we ship. */
    const val DIR_333 = "3.3.3"
    const val DIR_343 = "3.4.3"

    /**
     * Encodes a version as an integer: `3.3.3` becomes 333, `3.4.1` becomes 341.
     * Returns 0 when the manifest names no LWJGL at all, which the callers treat as
     * LWJGL 3 rather than as an error.
     */
    fun detectVersion(libraryNames: List<String>): Int {
        for (name in libraryNames) {
            val prefix = CORE_COORDINATES.firstOrNull { name.startsWith(it) } ?: continue
            val encoded = name.substring(prefix.length)
                .takeWhile { it.isDigit() || it == '.' }
                .filter { it != '.' }
                .toIntOrNull()
            if (encoded != null && encoded in MIN_VERSION..MAX_VERSION) return encoded
        }
        return 0
    }

    /** 3.4.1 and newer use the 3.4.3 set; everything else, including LWJGL 2, uses 3.3.3. */
    fun versionDir(encodedVersion: Int): String = if (encodedVersion >= 341) DIR_343 else DIR_333

    /** Where the natives for a version live, under the component root. */
    fun nativesDir(componentsRoot: String, encodedVersion: Int, abi: String): String =
        "$componentsRoot/lwjgl/${versionDir(encodedVersion)}/natives/$abi"
}
