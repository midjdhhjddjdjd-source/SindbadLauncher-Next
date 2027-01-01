/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine.exec

import com.sindbad.engine.plan.LaunchPlan
import java.io.File

/**
 * Makes a runtime's own libraries resolvable, once, for every path that starts a JVM.
 *
 * `JLI_Launch` opens `libjli.so` by bare name, so the loader has to be able to find it
 * before the JVM entry is called. Two things do that, and both are needed: the loader
 * search path, and the library itself opened by its absolute path first, which is what
 * 10.8.11 did in `Launcher.kt:566` and why its launches worked.
 *
 * The self-check and the real launch both call this. They failed apart from each other
 * once already, and the difference between them was exactly this preparation.
 */
object RuntimeLoader {

    /** The directories the loader searches for a runtime's libraries. */
    fun loaderPath(java: LaunchPlan.Java): String = listOf(
        java.libDir,
        File(java.libDir, "jli").path,
        File(java.libDir, "server").path,
    ).joinToString(":")

    /**
     * Prepares the process for a JVM start: sets the search path, then opens the
     * runtime's own libraries by absolute path, libjli first. Returns null on success and
     * the reason when the runtime cannot be made loadable, which is a refusal rather than
     * a crash.
     */
    fun prepare(platform: PlatformExec, java: LaunchPlan.Java): String? {
        platform.setLdLibraryPath(loaderPath(java))
        var jliFailure: String? = null
        for (library in java.dlopenLibraries) {
            val error = platform.dlopen(library)
            if (error != null && library.endsWith("libjli.so")) {
                // libjli is the one that must load: without it the JVM entry cannot even
                // be found, and every later failure is a symptom of this one.
                jliFailure = "$library: $error"
            }
        }
        return jliFailure?.let { "the runtime's libjli.so could not be loaded: $it" }
    }
}
