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
 * NativeBridge for the loader path, chdir and dlopen, and VmLauncher for the last
 * step.
 */
interface PlatformExec {
    fun setEnv(key: String, value: String)

    /** Resolves a runtime handle such as DALVIK_JAVAVM. Null when unknown. */
    fun bindRuntimeHandle(key: String): String?

    fun chdir(path: String)

    /**
     * Sets the loader's search path before any runtime library is loaded. A runtime
     * library is loaded by absolute path, but its own dependencies are found through
     * this path, so without it the first `dlopen` fails on a device.
     */
    fun setLdLibraryPath(path: String) = Unit

    /**
     * Loads a shared library. Returns null on success and the loader's own error text
     * on failure, so the reason reaches the person reading the screen.
     */
    fun dlopen(path: String): String?

    /**
     * Loads a library the app itself ships, by its bare name (`openal` for
     * `libopenal.so`), through the loader's own search. This is the load that survives a
     * packaging change: `System.loadLibrary` finds the library inside the APK when the
     * natives are not extracted, where an absolute path under the install directory does
     * not exist at all. Returns null on success and the reason on failure.
     */
    fun loadShippedLibrary(name: String): String? = dlopen(name)

    /** Shared libraries under [dir], recursively, sorted. */
    fun listSharedLibraries(dir: String): List<String>

    /**
     * Called once, immediately before [launchJvm] and after every stage has been
     * announced. The host writes its last record here, so a child that dies inside the
     * JVM leaves STARTING behind rather than the stage before it. The default does
     * nothing, for hosts with no record to write.
     */
    fun beforeJvmStart() = Unit

    /** Starts the JVM and returns its exit code. */
    fun launchJvm(args: Array<String>): Int

    /**
     * Whether the process that just ended was killed by a signal rather than
     * exiting. Only the host knows, because only the host holds the exit trap.
     * The default keeps the JVM-only hosts and the tests honest: no signal.
     */
    fun lastExitWasSignal(): Boolean = false
}
