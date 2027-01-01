/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 */

package com.sindbad.engine

/**
 * What a launch came to. The host renders one screen per case.
 *
 * [DiedBeforeAFrame] is not a crash and must never be presented as one: the launch
 * did not start, and the user's next step is a different renderer or setting. It
 * carries the log path so the screen can offer Share log and Open log without
 * another lookup.
 */
sealed interface LaunchOutcome {
    data object DrewAFrameExitedCleanly : LaunchOutcome

    data class Crashed(val exitCode: Int, val isSignal: Boolean, val logPath: String) : LaunchOutcome

    data class DiedBeforeAFrame(val exitCode: Int, val logPath: String) : LaunchOutcome

    data object Cancelled : LaunchOutcome

    data class PlanRejected(
        val expectedSchema: Int,
        val foundSchema: Int?,
        val reason: String,
    ) : LaunchOutcome
}
