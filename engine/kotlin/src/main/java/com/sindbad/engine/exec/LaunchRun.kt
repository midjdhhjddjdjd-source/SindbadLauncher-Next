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

import com.sindbad.engine.LaunchOutcome
import com.sindbad.engine.plan.LaunchPlan
import com.sindbad.engine.plan.PlanParseResult
import com.sindbad.engine.watch.PreFrameRule
import java.io.File

/**
 * The engine's one entry point for running a plan.
 *
 * The host calls [run] with the plan Rust produced, an implementation of
 * [PlatformExec], and a way to ask whether the user cancelled. It gets back either a
 * finished launch carrying one of the five outcomes the host renders, or a refusal
 * that never became a launch. Nothing else in the engine decides what a launch came
 * to: [PreFrameRule] reads the marker, and this is the only place that calls it.
 *
 * The paths the host needs come back on [Result.Finished]: the log path, the marker
 * directory and the launch record path are all read from the plan, because Rust
 * decided them and the engine does not invent paths.
 */
object LaunchRun {

    /** Where a run has got to, for a progress line. Each stage happens once, in order. */
    enum class Stage {
        PARSING,
        BINDING_HANDLES,
        ENVIRONMENT,
        LIBRARIES,
        WORKING_DIRECTORY,
        STARTING,
        FINISHED,
    }

    sealed interface Result {
        /**
         * The plan was accepted, so [outcome] is always one of the five:
         * [LaunchOutcome.DrewAFrameExitedCleanly], [LaunchOutcome.Crashed],
         * [LaunchOutcome.DiedBeforeAFrame], [LaunchOutcome.Cancelled], or
         * [LaunchOutcome.PlanRejected] when the plan itself was refused.
         *
         * [exitCode] is null only for the cases where no process ran.
         */
        data class Finished(
            val outcome: LaunchOutcome,
            val logPath: String,
            val markerDir: String,
            val launchRecordPath: String,
            val javaHome: String,
            val runtimeName: String,
            val exitCode: Int?,
            /**
             * Libraries under the runtime that the sweep could not load, each with the
             * loader's own words. The run continued without them, so they are evidence
             * for the report rather than a reason the launch ended.
             */
            val skippedLibraries: List<String> = emptyList(),
        ) : Result

        /**
         * Nothing was started, and it is not the plan's fault: the build could not
         * bind a runtime handle, so there was no JVM to run. This is deliberately not
         * one of the five outcomes; it is a host-side failure to start, and the host
         * shows [reason] the way it shows a refusal.
         */
        data class Refused(val reason: String, val logPath: String) : Result
    }

    /**
     * Runs a plan that is still JSON-shaped, as the app gets it from the JNI call.
     *
     * A plan that does not parse comes back as [LaunchOutcome.PlanRejected] with the
     * reason, not as an exception: a refusal is an ordinary outcome with a screen.
     */
    fun run(
        planMap: Map<String, Any?>,
        platform: PlatformExec,
        cancelled: () -> Boolean = { false },
        onStage: (Stage) -> Unit = {},
    ): Result {
        // PARSING is announced once, by the run that does the parsing. Announcing it here
        // as well put the same stage in the log twice for one attempt, which makes the
        // only evidence from a device that dies unreadable.
        return when (val parsed = LaunchPlan.parse(planMap)) {
            is PlanParseResult.Rejected -> {
                onStage(Stage.FINISHED)
                Result.Finished(
                    outcome = LaunchOutcome.PlanRejected(
                        expectedSchema = parsed.expectedSchema,
                        foundSchema = parsed.foundSchema,
                        reason = parsed.reason,
                    ),
                    logPath = "",
                    markerDir = "",
                    launchRecordPath = "",
                    javaHome = "",
                    runtimeName = "",
                    exitCode = null,
                )
            }
            is PlanParseResult.Ok -> run(parsed.plan, platform, cancelled, onStage)
        }
    }

    /** Runs a plan that is already parsed, which is what a test does. */
    fun run(
        plan: LaunchPlan,
        platform: PlatformExec,
        cancelled: () -> Boolean = { false },
        onStage: (Stage) -> Unit = {},
    ): Result {
        onStage(Stage.PARSING)
        if (cancelled()) {
            onStage(Stage.FINISHED)
            return finished(plan, LaunchOutcome.Cancelled, exitCode = null)
        }

        // The executor announces BINDING_HANDLES and then ENVIRONMENT, in the order it
        // actually does them. Announcing ENVIRONMENT here put it before the handles were
        // bound, which is not the order the launch runs in.
        // Before anything runs: the frame marker is a file the game process writes and nothing
        // removes, so a launch that dies before a frame would otherwise be judged by the frame a
        // previous launch drew.
        val startedAt = System.currentTimeMillis()
        PreFrameRule.clearMarker(File(plan.exec.markerDir))

        val executor = LaunchPlanExecutor(platform, onStage)
        return when (val ran = executor.execute(plan)) {
            is LaunchPlanExecutor.Result.Refused -> {
                onStage(Stage.FINISHED)
                Result.Refused(ran.reason, plan.exec.logPath)
            }
            is LaunchPlanExecutor.Result.Ran -> {
                onStage(Stage.FINISHED)
                // PlatformExec reports an exit code and nothing else: there is no
                // signal bit to pass on. A non-zero exit with no frame is therefore
                // DiedBeforeAFrame rather than Crashed, which is the honest and the
                // safer reading: the launch did not start, and the next step is a
                // different renderer, not a crash report.
                val outcome = PreFrameRule.decide(
                    exitCode = ran.exitCode,
                    isSignal = platform.lastExitWasSignal(),
                    drewAFrame = PreFrameRule.drewAFrame(File(plan.exec.markerDir), notBefore = startedAt),
                    logPath = plan.exec.logPath,
                    cancelled = cancelled(),
                )
                finished(plan, outcome, ran.exitCode, ran.skipped)
            }
        }
    }

    private fun finished(
        plan: LaunchPlan,
        outcome: LaunchOutcome,
        exitCode: Int?,
        skipped: List<String> = emptyList(),
    ): Result.Finished =
        Result.Finished(
            outcome = outcome,
            logPath = plan.exec.logPath,
            markerDir = plan.exec.markerDir,
            launchRecordPath = plan.exec.launchRecordPath,
            javaHome = plan.java.home,
            runtimeName = plan.java.runtimeName,
            exitCode = exitCode,
            skippedLibraries = skipped,
        )
}
