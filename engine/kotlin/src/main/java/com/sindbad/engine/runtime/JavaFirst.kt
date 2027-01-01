/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 *
 * Ported from Zalith Launcher 2 (GPL-3.0), components/jre/JavaFirstPolicy.kt.
 */

package com.sindbad.engine.runtime

/** What to do about Java before the game content is fetched. */
sealed interface JavaFirstDecision {
    data object NothingToDo : JavaFirstDecision

    data class InstallFirst(val runtimeName: String, val majorVersion: Int) : JavaFirstDecision

    data class Unavailable(val requiredMajor: Int) : JavaFirstDecision
}

/**
 * Whether to install a Java runtime before downloading the game.
 *
 * The point of doing this first is that a download that cannot be launched is wasted
 * bandwidth on a phone that may not have much of it.
 */
object JavaFirst {
    /**
     * @param requiredMajor what the version needs
     * @param installed installed runtimes as name to major version
     * @param bundled true for an offline build, whose runtimes ship inside the APK
     * @param available runtimes that could be downloaded, ascending by major
     */
    fun decide(
        requiredMajor: Int,
        installed: List<Pair<String, Int>>,
        bundled: Boolean,
        available: List<Pair<String, Int>>,
    ): JavaFirstDecision {
        if (installed.any { it.second >= requiredMajor }) return JavaFirstDecision.NothingToDo
        if (bundled) return JavaFirstDecision.NothingToDo
        val candidate = available.filter { it.second >= requiredMajor }.minByOrNull { it.second }
            ?: return JavaFirstDecision.Unavailable(requiredMajor)
        return JavaFirstDecision.InstallFirst(candidate.first, candidate.second)
    }
}
