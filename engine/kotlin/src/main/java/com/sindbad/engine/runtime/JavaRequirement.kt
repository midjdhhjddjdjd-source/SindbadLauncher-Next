/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 *
 * Ported from Zalith Launcher 2 (GPL-3.0), game/launch/GameLauncher.kt.
 */

package com.sindbad.engine.runtime

/**
 * Which Java a version needs.
 *
 * The rule is one line of code and three years of surprises: read
 * `javaVersion.majorVersion` from the version manifest, fall back to 8 when it is
 * absent, and treat Babric as 17 because it says so nowhere in the manifest.
 */
object JavaRequirement {
    /** What a manifest without `javaVersion` means, and what every old version wants. */
    const val FALLBACK_MAJOR = 8

    /** Babric's own recommendation; it is not expressed in the manifest. */
    const val BABRIC_MAJOR = 17

    /**
     * @param manifestMajor `javaVersion.majorVersion` from the resolved manifest, or null
     * @param loader the primary mod loader's name, or null for vanilla
     */
    fun requiredMajor(manifestMajor: Int?, loader: String?): Int = when {
        loader.equals("babric", ignoreCase = true) -> BABRIC_MAJOR
        manifestMajor != null && manifestMajor > 0 -> manifestMajor
        else -> FALLBACK_MAJOR
    }

    /** The runtime family name a major version maps to, as the launcher names its own. */
    fun familyName(major: Int): String = when {
        major <= 8 -> "jre8"
        major <= 17 -> "jre17"
        major <= 21 -> "jre21"
        else -> "jre25"
    }

    /** True when a runtime of [runtimeMajor] can run something that needs [requiredMajor]. */
    fun satisfies(runtimeMajor: Int, requiredMajor: Int): Boolean = runtimeMajor >= requiredMajor

    /**
     * The closest runtime that satisfies the requirement: the smallest major that is
     * still enough. Null when nothing installed is enough.
     */
    fun nearestSatisfying(installed: List<Pair<String, Int>>, requiredMajor: Int): Pair<String, Int>? =
        installed.filter { it.second >= requiredMajor }.minByOrNull { it.second }
}
