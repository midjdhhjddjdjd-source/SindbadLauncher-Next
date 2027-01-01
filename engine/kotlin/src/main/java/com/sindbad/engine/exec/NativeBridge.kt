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
 * The natives the launch path needs, and nothing else.
 *
 * **This list is a boundary, not a starting point.** The old launcher had one bridge
 * class carrying about twenty natives: window setup, input, clipboard, AWT frames and
 * the GL bridges as well as these. They are not here because they belong to the
 * renderer, and pulling them in would drag the renderer into the launch path through a
 * file that looks like a helper. When the renderer lift needs them, it gets its own
 * bridge with its own reason, and this file does not grow.
 *
 * [setLdLibraryPath] is the sixth and it earned its place the hard way: without it the
 * loader cannot find a runtime library's own dependencies, and the first `dlopen` of
 * `libjli.so` fails on a device with a message that does not say why.
 *
 * The native library is `libsindbad_jvm.so`, built from `engine/native/`. It is
 * Android-only; these declarations compile on a plain JVM so the engine's checks can
 * run in CI, and nothing here is called by them.
 */
object NativeBridge {

    /**
     * Whether the library is in this process, and why not when it is not.
     *
     * Every method below goes through [ensureLoaded] first. A JNI call made before the
     * library is loaded throws `UnsatisfiedLinkError`, which is an Error rather than an
     * exception: it does not get caught by a `catch (e: Exception)`, and in a service it
     * ends the process. A launch that cannot reach its natives must be able to say so.
     */
    @Volatile
    private var loadFailure: String? = null

    @Volatile
    private var loaded = false

    /** Loads the library once. Safe to call from anywhere, any number of times. */
    @Synchronized
    fun ensureLoaded(): String? {
        if (loaded) return null
        loadFailure?.let { return it }
        return try {
            System.loadLibrary("sindbad_jvm")
            loaded = true
            null
        } catch (error: Throwable) {
            val reason = error.message ?: error.toString()
            loadFailure = reason
            reason
        }
    }

    /** Loads the library once. Kept for hosts that only want to warm it up. */
    fun load() {
        ensureLoaded()
    }

    private fun guard(fallback: String): String? = ensureLoaded()?.let { "the launch native library is not loaded: $it" } ?: null

    /** Changes the process working directory. Returns 0 on success. */
    @JvmStatic
    private external fun nativeChdir(path: String): Int

    /** Changes the working directory. Returns 0 on success, -1 when the native is missing. */
    @JvmStatic
    fun chdir(path: String): Int = if (guard("") != null) -1 else nativeChdir(path)

    /**
     * Loads a shared library into this process.
     *
     * Returns null on success and the loader's own words on failure, because "it
     * failed" costs a device run: a missing file and an unresolved dependency look
     * the same without `dlerror()`.
     */
    @JvmStatic
    private external fun nativeDlopen(path: String): String?

    /**
     * Loads a shared library. Returns null on success and the loader's own words on
     * failure, including the case where the native library itself is not loaded: the
     * caller gets a reason either way, never a thrown Error.
     */
    @JvmStatic
    fun dlopen(path: String): String? = guard("") ?: nativeDlopen(path)

    /** Sets the loader's search path, so a library's dependencies can be found. */
    @JvmStatic
    private external fun nativeSetLdLibraryPath(path: String)

    /** Sets the loader's search path. Does nothing when the native is missing. */
    @JvmStatic
    fun setLdLibraryPath(path: String) {
        if (guard("") == null) nativeSetLdLibraryPath(path)
    }

    /**
     * Points this process's stdout and stderr at [path], appending, and returns whether
     * it worked. The JVM reports a failure to start on stderr; in a service process
     * there is no console, so without this the reason is written to nothing.
     */
    @JvmStatic
    private external fun nativeRedirectStdio(path: String): Boolean

    /** Points stdout and stderr at [path]. False when it could not be done. */
    @JvmStatic
    fun redirectStdio(path: String): Boolean = guard("") == null && nativeRedirectStdio(path)

    /** The process's JavaVM pointer, as `DALVIK_JAVAVM` wants it. */
    @JvmStatic
    private external fun nativeGetJavaVMPointer(): Long

    /** The process's JavaVM pointer, or 0 when the native is missing. */
    @JvmStatic
    fun getJavaVMPointer(): Long = if (guard("") != null) 0L else nativeGetJavaVMPointer()

    /** A string for a jobject the host holds, such as the application global ref. */
    @JvmStatic
    private external fun nativeJObjectToString(value: Any?): String?

    /** A string for a jobject the host holds, or null when the native is missing. */
    @JvmStatic
    fun jObjectToString(value: Any?): String? = guard("") ?: nativeJObjectToString(value)
}
