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
 * Starts the JVM, and is the last thing a launch does.
 *
 * The native side is OpenJDK's own launcher entry, the one the old tree carried as
 * `com.oracle.dalvik.VMLauncher`: it finds `libjli.so`, takes `JLI_Launch` from it and
 * hands it the argument array the plan already decided. It returns the JVM's exit
 * code, or -1 when `libjli.so` or `JLI_Launch` cannot be found.
 *
 * Nothing here decides what the exit means; that is the pre-frame rule's job.
 */
object VmLauncher {

    /** Starts the JVM with a finished argument array and returns its exit code. */
    @JvmStatic
    external fun launchJVM(args: Array<String>): Int
}
