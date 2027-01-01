/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine.watch

import com.sindbad.engine.LaunchOutcome
import java.io.File

/**
 * The one place that decides what a finished launch means.
 *
 * No other code in this module or the host may read the frame marker. The rule is
 * simple and it is load-bearing: a launch that never drew a frame is not a crash.
 * It did not start, and the user's next step is a different renderer, not a crash
 * report.
 */
object PreFrameRule {
    /** Written by the game process once the swap chain is actually advancing. */
    const val MARKER_FRAMES = "frames-presented"

    /**
     * Decides the outcome from facts the host already has.
     *
     * @param cancelled true when the user cancelled the launch before it began
     * @param drewAFrame the result of [drewAFrame] at the moment the process exited
     * @param isSignal whether the process died from a signal. Nothing in the host
     *   reports this yet, so it is always false today; it stays in the signature
     *   because the case it separates is already here to fill.
     */
    fun decide(
        exitCode: Int,
        isSignal: Boolean,
        drewAFrame: Boolean,
        logPath: String,
        cancelled: Boolean = false,
    ): LaunchOutcome = when {
        cancelled -> LaunchOutcome.Cancelled
        // A clean exit is a launch only if the game actually drew. The JVM can exit
        // zero while the game never presented a frame, and calling that a success is
        // the silent failure the marker exists to catch.
        drewAFrame && exitCode == 0 -> LaunchOutcome.DrewAFrameExitedCleanly
        !drewAFrame && !isSignal -> LaunchOutcome.DiedBeforeAFrame(exitCode, logPath)
        else -> LaunchOutcome.Crashed(exitCode, isSignal, logPath)
    }

    /** Reads the marker. The only call site allowed to. */
    fun drewAFrame(markerDir: File): Boolean = File(markerDir, MARKER_FRAMES).exists()
}
