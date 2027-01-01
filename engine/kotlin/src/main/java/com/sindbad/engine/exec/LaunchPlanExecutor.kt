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

/**
 * Runs a plan: environment, working directory, runtime libraries, then the JVM.
 *
 * This is the whole of what the engine does below the argument array. The order is
 * the part that matters and it is fixed: handles are bound first, the environment
 * is set before the working directory changes, and every library is loaded before
 * the JVM starts.
 */
class LaunchPlanExecutor(private val platform: PlatformExec) {

    sealed interface Result {
        /** The JVM ran and exited with [exitCode]. What that means is the pre-frame rule's job. */
        data class Ran(val exitCode: Int) : Result

        /** Nothing was started. [reason] is safe to show and to log. */
        data class Refused(val reason: String) : Result
    }

    fun execute(plan: LaunchPlan): Result {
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

        platform.chdir(plan.exec.cwd)

        for (library in plan.java.dlopenLibraries) {
            platform.dlopen(library)
        }
        for (dir in plan.java.dlopenAllUnder) {
            for (library in platform.listSharedLibraries(dir)) {
                platform.dlopen(library)
            }
        }

        return Result.Ran(platform.launchJvm(plan.exec.args.toTypedArray()))
    }
}
