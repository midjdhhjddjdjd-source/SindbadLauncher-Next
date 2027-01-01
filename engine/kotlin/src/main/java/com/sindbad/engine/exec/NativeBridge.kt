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

    /** Loads the library once. The host calls this before the first launch. */
    fun load() {
        System.loadLibrary("sindbad_jvm")
    }

    /** Changes the process working directory. Returns 0 on success. */
    @JvmStatic
    external fun chdir(path: String): Int

    /**
     * Loads a shared library into this process.
     *
     * Returns null on success and the loader's own words on failure, because "it
     * failed" costs a device run: a missing file and an unresolved dependency look
     * the same without `dlerror()`.
     */
    @JvmStatic
    external fun dlopen(path: String): String?

    /** Sets the loader's search path, so a library's dependencies can be found. */
    @JvmStatic
    external fun setLdLibraryPath(path: String)

    /**
     * Points this process's stdout and stderr at [path], appending, and returns whether
     * it worked. The JVM reports a failure to start on stderr; in a service process
     * there is no console, so without this the reason is written to nothing.
     */
    @JvmStatic
    external fun redirectStdio(path: String): Boolean

    /** The process's JavaVM pointer, as `DALVIK_JAVAVM` wants it. */
    @JvmStatic
    external fun getJavaVMPointer(): Long

    /** A string for a jobject the host holds, such as the application global ref. */
    @JvmStatic
    external fun jObjectToString(value: Any?): String?
}
