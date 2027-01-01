package com.sindbad.launcher.next.launch

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import com.sindbad.engine.exec.LaunchRun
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
 */
class LaunchService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val planJson = intent?.getStringExtra(LaunchProtocol.EXTRA_PLAN).orEmpty()
        val instance = intent?.getStringExtra(LaunchProtocol.EXTRA_INSTANCE).orEmpty()
        if (planJson.isBlank() || instance.isBlank()) {
            Log.w(TAG, "a launch was started without a plan or an instance")
            stopSelf(startId)
            return START_NOT_STICKY
        }

        Thread({
            try {
                val runner = LaunchRunner(this)
                val result = runner.run(planJson, instance, onStage = {})
                LaunchProtocol.writeResult(this, instance, describe(result))
                LaunchAttempt.clear(this)
            } catch (error: Throwable) {
                Log.e(TAG, "the launch ended without a result: ${error.message}", error)
                LaunchAttempt.record(
                    this,
                    instance,
                    stage = null,
                    step = "the engine threw before returning",
                    reason = error.message ?: error.toString(),
                )
            } finally {
                stopSelf(startId)
            }
        }, "sindbad-launch").start()
        return START_NOT_STICKY
    }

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
