/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine.runtime

/** The file facts the probe needs, injected so it can be tested without a filesystem. */
interface FileProbe {
    fun exists(path: String): Boolean
}

sealed interface RuntimeProbeResult {
    data object Ready : RuntimeProbeResult

    /** The root is there but not a Java home: the usual cause is a half-finished unpack. */
    data class NotAJavaHome(val missing: List<String>) : RuntimeProbeResult

    /** The runtime is a JDK 8 layout, whose JRE lives in `jre/` under the root. */
    data object Jdk8Layout : RuntimeProbeResult
}

/**
 * Checks an installed runtime before a launch.
 *
 * It answers one question: is there a JVM here that can actually be loaded? The
 * libraries are checked because a runtime that lost one of them fails deep inside
 * dlopen with a message nobody can act on, while the same problem here is a line
 * that says which file is missing.
 */
object RuntimeProbe {
    /**
     * @param javaHome the plan's `java.home`, already resolved by Rust. For a JDK 8
     *   runtime that is the `jre/` directory, and the engine must not append it: the
     *   layout is Rust's to know, the same way every other path is.
     * @param libraries the plan's `java.dlopen_libraries`: the files the engine will load
     * @param isJdk8 only affects what the result reports, never the path
     */
    fun check(
        files: FileProbe,
        javaHome: String,
        libraries: List<String>,
        isJdk8: Boolean = false,
    ): RuntimeProbeResult {
        val missing = buildList {
            if (!files.exists("$javaHome/bin/java")) add("$javaHome/bin/java")
            libraries.forEach { if (!files.exists(it)) add(it) }
        }
        return when {
            missing.isNotEmpty() -> RuntimeProbeResult.NotAJavaHome(missing)
            isJdk8 -> RuntimeProbeResult.Jdk8Layout
            else -> RuntimeProbeResult.Ready
        }
    }
}
