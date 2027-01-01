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

/**
 * The platform calls the engine makes. Everything Android-specific sits behind
 * this interface, so the launch sequence itself is plain Kotlin and can be tested
 * on a JVM.
 *
 * On Android the implementation is a thin wrapper: Os.setenv for the environment,
 * ZLBridge for chdir and dlopen, and VMLauncher.launchJVM for the last step.
 */
interface PlatformExec {
    fun setEnv(key: String, value: String)

    /** Resolves a runtime handle such as DALVIK_JAVAVM. Null when unknown. */
    fun bindRuntimeHandle(key: String): String?

    fun chdir(path: String)

    fun dlopen(path: String)

    /** Shared libraries under [dir], recursively, sorted. */
    fun listSharedLibraries(dir: String): List<String>

    /** Starts the JVM and returns its exit code. */
    fun launchJvm(args: Array<String>): Int

    /**
     * Whether the process that just ended was killed by a signal rather than
     * exiting. Only the host knows, because only the host holds the exit trap.
     * The default keeps the JVM-only hosts and the tests honest: no signal.
     */
    fun lastExitWasSignal(): Boolean = false
}
