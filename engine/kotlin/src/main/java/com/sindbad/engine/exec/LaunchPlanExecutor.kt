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
        /** The JVM ran and exited with [exitCode]. What that means is the pre-frame rule's job. */
        data class Ran(val exitCode: Int) : Result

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
        for ((key, value) in bound) {
            platform.setEnv(key, value)
        }

        // The loader path first, because a runtime library is opened by absolute path
        // and its dependencies are not: without this, libjli.so is found and its
        // dependencies are not, which reads as a bare failure. The directories are the
        // runtime's own and the two the plan already names, not paths the engine
        // invents: a JDK keeps libjli in lib/jli, libjvm in lib/server, and the rest
        // flat in lib.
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
        for (dir in plan.java.dlopenAllUnder) {
            for (library in platform.listSharedLibraries(dir)) {
                val error = platform.dlopen(library)
                if (error != null) {
                    return Result.Refused("dlopen of $library failed: $error")
                }
            }
        }
        for (library in plan.exec.engineLibraries) {
            val error = platform.dlopen(library)
            if (error != null) {
                return Result.Refused("dlopen of $library failed: $error")
            }
        }

        onStage(LaunchRun.Stage.WORKING_DIRECTORY)
        platform.chdir(plan.exec.cwd)

        onStage(LaunchRun.Stage.STARTING)
        return Result.Ran(platform.launchJvm(plan.exec.args.toTypedArray()))
    }

    /**
     * The directories the loader searches, in order: the runtime's jli, server and lib,
     * then the natives the plan names. The runtime part follows the JRE layout, which
     * is the one thing here the plan does not spell out field by field.
     */
    private fun loaderPath(plan: LaunchPlan): String {
        val home = File(plan.java.home)
        val dirs = listOf(
            File(File(home, "lib"), "jli"),
            File(File(home, "lib"), "server"),
            File(home, "lib"),
            File(plan.files.nativesDir),
            File(plan.files.lwjglNativesDir),
        )
        return dirs.map { it.absolutePath }.joinToString(":")
    }
}
