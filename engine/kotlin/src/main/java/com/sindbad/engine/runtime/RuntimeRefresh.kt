/*
 * Sindbad Launcher Next - launch engine
 * Copyright (C) 2026 Sindbad Launcher contributors
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version. See the LICENSE file at the repository root.
 *
 * Ported from Zalith Launcher 2 (GPL-3.0), components/jre/RuntimeRefreshPolicy.kt,
 * which is itself a port of MojoLauncher's NewJREUtil (LGPL-3.0).
 */

package com.sindbad.engine.runtime

/** What to do about a runtime before a launch. */
enum class LaunchDecision { NOTHING_TO_DO, INSTALL }

/**
 * The three-day rule: a runtime that is already installed and matches the pinned
 * manifest is not checked again for three days, so a launch does not hit the network
 * for a package it already has.
 *
 * With a pinned manifest, which is what the app ships, the timestamp is irrelevant:
 * [decide] installs only when the version differs or the runtime is missing. The
 * timestamp is used by [needsInstall], the stricter rule for a remote manifest,
 * where a stale check does ask for one more look.
 */
object RuntimeRefresh {
    /** Three days, in seconds. Same value MojoLauncher uses. */
    const val RECHECK_INTERVAL_SECONDS: Long = 259_200L

    /** @param lastCheckedSeconds -1 when never checked */
    fun shouldRecheck(lastCheckedSeconds: Long, nowSeconds: Long): Boolean {
        if (lastCheckedSeconds < 0L) return true
        return nowSeconds - lastCheckedSeconds >= RECHECK_INTERVAL_SECONDS
    }

    /** The rule a launch uses when the manifest is pinned inside the app. */
    fun decide(installedVersion: String?, pinnedVersion: String): LaunchDecision =
        if (installedVersion != null && installedVersion == pinnedVersion) {
            LaunchDecision.NOTHING_TO_DO
        } else {
            LaunchDecision.INSTALL
        }

    /** The stricter rule for a remote manifest: also rechecks after the interval. */
    fun needsInstall(
        installedVersion: String?,
        manifestVersion: String,
        lastCheckedSeconds: Long,
        nowSeconds: Long,
    ): Boolean {
        if (installedVersion == null) return true
        if (installedVersion != manifestVersion) return true
        return shouldRecheck(lastCheckedSeconds, nowSeconds)
    }
}
