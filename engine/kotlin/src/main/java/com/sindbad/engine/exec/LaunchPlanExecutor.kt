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
 * Runs a plan: environment, loader path, working directory, runtime libraries, then
 * the JVM.
 *
 * This is the whole of what the engine does below the argument array. The order is
 * the part that matters and it is fixed: handles are bound first, the environment is
 * set before the working directory changes, the loader path is set before the first
 * library is loaded, and every library is loaded before the JVM starts.
 */
class LaunchPlanExecutor(
    private val platform: PlatformExec,
    private val onStage: (LaunchRun.Stage) -> Unit = {},
) {

    sealed interface Result {
        /**
         * The JVM ran and exited with [exitCode]. What that means is the pre-frame
         * rule's job.
         *
         * [skipped] holds the libraries the sweep could not load, each with the
         * loader's own words. They are not a failure: the sweep's job is to try every
         * library under the runtime, and a pack can carry one that no launch path
         * needs. The old launcher logged them and carried on, and so does this.
         */
        data class Ran(val exitCode: Int, val skipped: List<String> = emptyList()) : Result

        /** Nothing was started. [reason] is safe to show and to log. */
        data class Refused(val reason: String) : Result
    }

    fun execute(plan: LaunchPlan): Result {
        onStage(LaunchRun.Stage.BINDING_HANDLES)
        val bound = LinkedHashMap<String, String>()
        for (key in plan.exec.runtimeBoundEnv) {
            val value = platform.bindRuntimeHandle(key)
                ?: return Result.Refused("this build cannot bind '$key' at exec time")
            bound[key] = value
        }

        for ((key, value) in plan.exec.env) {
            platform.setEnv(key, value)
        }
        onStage(LaunchRun.Stage.ENVIRONMENT)
        for ((key, value) in bound) {
            platform.setEnv(key, value)
        }

        // The loader path first, because a runtime library is opened by absolute path
        // and its dependencies are not: without this, libjli.so is found and its
        // dependencies are not, which reads as a bare failure. Every directory below is
        // a value from the plan; the engine joins nothing.
        onStage(LaunchRun.Stage.LIBRARIES)
        platform.setLdLibraryPath(loaderPath(plan))

        // The order is the old engine's: the runtime's libraries first, then everything
        // under the runtime root, then the engine's own libraries, then the working
        // directory changes, and only then does the JVM start.
        for (library in plan.java.dlopenLibraries) {
            val error = platform.dlopen(library)
            if (error != null) {
                return Result.Refused("dlopen of $library failed: $error")
            }
        }
        val skipped = ArrayList<String>()
        for (dir in plan.java.dlopenAllUnder) {
            for (library in platform.listSharedLibraries(dir)) {
                val error = platform.dlopen(library)
                if (error != null) {
                    // Recorded, not fatal: the libraries the launch requires were named
                    // above and are the only ones a failure here can stop. A wrong-arch
                    // library that no launch path opens lands here and the run goes on.
                    skipped.add("$library: $error")
                }
            }
        }
        // The engine's own libraries are shipped in the APK, so they are loaded by name
        // first: that is the load that works whether or not the natives were extracted.
        // The absolute path is the fallback for a build that does extract them.
        for (library in plan.exec.engineLibraries) {
            val fileName = library.substringAfterLast('/')
            val bareName = fileName.removePrefix("lib").removeSuffix(".so")
            val byName = platform.loadShippedLibrary(bareName)
            if (byName == null) continue
            val byPath = platform.dlopen(library)
            if (byPath == null) continue
            return Result.Refused(
                "this build ships $fileName but the loader could not find it, which is a " +
                    "packaging defect in the app rather than a missing file: loading it by " +
                    "name failed ($byName) and so did $library ($byPath)"
            )
        }

        onStage(LaunchRun.Stage.WORKING_DIRECTORY)
        platform.chdir(plan.exec.cwd)

        onStage(LaunchRun.Stage.STARTING)
        // The last thing written before the JVM takes the process over. After this line
        // nothing of ours runs again if the JVM ends the process.
        platform.beforeJvmStart()
        return Result.Ran(platform.launchJvm(plan.exec.args.toTypedArray()), skipped)
    }

    /**
     * The directories the loader searches, in order: the runtime's jli, server and lib,
     * then the natives the plan names. The runtime part follows the JRE layout, which
     * is the one thing here the plan does not spell out field by field.
     */
    private fun loaderPath(plan: LaunchPlan): String {
        val dirs = listOf(
            plan.java.libDir,
            File(plan.java.libDir, "jli").path,
            File(plan.java.libDir, "server").path,
            plan.files.nativesDir,
            plan.files.lwjglNativesDir,
        )
        return dirs.joinToString(":")
    }
}
