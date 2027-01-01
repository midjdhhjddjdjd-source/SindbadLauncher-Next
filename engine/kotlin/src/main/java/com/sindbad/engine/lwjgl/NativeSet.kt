/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine.lwjgl

import com.sindbad.engine.runtime.FileProbe

/** What a natives directory must and must not contain. */
object NativeSet {
    /**
     * The libraries every version of the set needs. Taken from the two AARs we ship,
     * not from memory: 3.4.3 adds SDL3 and spng on top of the 3.3.3 list.
     */
    private val COMMON = listOf(
        "liblwjgl.so",
        "liblwjgl_opengl.so",
        "liblwjgl_nanovg.so",
        "liblwjgl_stb.so",
        "liblwjgl_tinyfd.so",
        "liblwjgl_vma.so",
        "libfreetype.so",
        "libshaderc.so",
    )

    private val ONLY_343 = listOf("libSDL3.so", "liblwjgl_spng.so")

    /**
     * The 26.x games load spirv-cross by soname out of this directory. It comes from
     * our own build (`libs/spirv-cross-natives.aar`), not from LWJGL.
     */
    const val SPIRV_CROSS = "libspirv-cross.so"

    fun required(versionDir: String): List<String> = when (versionDir) {
        LwjglRule.DIR_343 -> COMMON + ONLY_343 + SPIRV_CROSS
        LwjglRule.DIR_333 -> COMMON
        else -> throw IllegalArgumentException("unknown LWJGL natives set '$versionDir'")
    }

    sealed interface Result {
        data object Ready : Result

        /** Files that should be there and are not. */
        data class Missing(val files: List<String>) : Result

        /**
         * Files that must not be there and are. The 3.3.3 set carrying spirv-cross is
         * the case that matters: the game then loads a library built for the other set
         * and fails somewhere unrelated.
         */
        data class Unexpected(val files: List<String>) : Result
    }

    fun check(probe: FileProbe, nativesDir: String, versionDir: String): Result {
        val required = required(versionDir)
        val missing = required.filterNot { probe.exists("$nativesDir/$it") }
        if (missing.isNotEmpty()) return Result.Missing(missing)
        if (versionDir == LwjglRule.DIR_333 && probe.exists("$nativesDir/$SPIRV_CROSS")) {
            return Result.Unexpected(listOf(SPIRV_CROSS))
        }
        return Result.Ready
    }
}
