package com.sindbad.launcher.next.launch

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.sindbad.engine.exec.LaunchRun
import com.sindbad.engine.exec.NativeBridge
import com.sindbad.launcher.next.data.LaunchAttempt
import com.sindbad.launcher.next.data.LaunchProtocol
import com.sindbad.launcher.next.data.LaunchResult
import com.sindbad.launcher.next.data.LaunchRunner

/**
 * Runs one launch, in the `:game` process, and writes down what it came to.
 *
 * This is the only place a JVM is started. It is a separate process because the
 * JVM ends the process it runs in: in the main process that is the launcher
 * disappearing, and here it is a service ending, which the app can see and
 * report.
 *
 * Nothing in here is allowed to take the process down before it has written a
 * result. The library load, the stdio redirect and the engine itself can all
 * throw, and each of them is inside the same guard: a launch that cannot start is
 * a REFUSED card with the reason, never a crash and never a restart loop.
 */
class LaunchService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val planJson = intent?.getStringExtra(LaunchProtocol.EXTRA_PLAN).orEmpty()
        val instance = intent?.getStringExtra(LaunchProtocol.EXTRA_INSTANCE).orEmpty()

        // Evidence before setup: the child's own line, written before anything
        // that can fail, so a run that dies in start-up still shows where.
        LaunchAttempt.record(this, instance, stage = null, step = "the launch process started")

        if (planJson.isBlank() || instance.isBlank()) {
            Log.w(TAG, "a launch was started without a plan or an instance")
            finish(
                instance,
                refused("the launch process was started without a plan or an instance"),
                startId,
            )
            return START_NOT_STICKY
        }

        Thread({
            try {
                // The child process does not inherit the main process's loaded
                // libraries, so this is the first thing that has to happen here.
                NativeBridge.load()
            } catch (error: Throwable) {
                Log.e(TAG, "the launch native library did not load: ${error.message}", error)
                finish(
                    instance,
                    refused("the launch library did not load: ${error.message ?: error}"),
                    startId,
                )
                return@Thread
            }

            // THE STDIO REDIRECT GOES HERE, inside the same guard as the load:
            //
            //     NativeBridge.redirectStdio(LaunchProtocol.logPath(this, instance).path)
            //
            // It is not called in this commit because `redirectStdio` is not on
            // NativeBridge in this tree yet; the build that has it puts the call
            // on this line, inside a try/catch that turns a failure into the
            // REFUSED result below, never into a crash.

            try {
                val runner = LaunchRunner(this)
                val result = runner.run(planJson, instance, onStage = {})
                finish(instance, describe(result), startId)
            } catch (error: Throwable) {
                Log.e(TAG, "the launch ended without a result: ${error.message}", error)
                LaunchAttempt.record(
                    this,
                    instance,
                    stage = null,
                    step = "the engine threw before returning",
                    reason = error.message ?: error.toString(),
                )
                finish(
                    instance,
                    refused("the engine stopped: ${error.message ?: error}"),
                    startId,
                )
            }
        }, "sindbad-launch").start()
        return START_NOT_STICKY
    }

    /** Writes the result once, then ends this service so nothing restarts it. */
    private fun finish(instance: String, result: LaunchResult, startId: Int) {
        if (result.kind == LaunchResult.Kind.FINISHED) {
            LaunchAttempt.clear(this)
        }
        runCatching { LaunchProtocol.writeResult(this, instance, result) }
            .onFailure { error -> Log.e(TAG, "could not write the result: ${error.message}") }
        stopSelf(startId)
    }

    private fun refused(reason: String) = LaunchResult(
        kind = LaunchResult.Kind.REFUSED,
        outcome = "",
        exitCode = null,
        reason = reason,
        logPath = "",
        stage = LaunchAttempt.read(this)?.stage,
        runtimeName = null,
        javaHome = null,
    )

    private fun describe(result: LaunchRun.Result): LaunchResult = when (result) {
        is LaunchRun.Result.Refused -> LaunchResult(
            kind = LaunchResult.Kind.REFUSED,
            outcome = "",
            exitCode = null,
            reason = result.reason,
            logPath = result.logPath,
            stage = LaunchAttempt.read(this)?.stage,
            runtimeName = null,
            javaHome = null,
        )

        is LaunchRun.Result.Finished -> LaunchResult(
            kind = LaunchResult.Kind.FINISHED,
            outcome = result.outcome.javaClass.simpleName,
            exitCode = result.exitCode,
            reason = null,
            logPath = result.logPath,
            stage = LaunchAttempt.read(this)?.stage,
            runtimeName = result.runtimeName,
            javaHome = result.javaHome,
            skippedLibraries = result.skippedLibraries,
        )
    }

    companion object {
        private const val TAG = "SindbadLaunch"
    }
}
