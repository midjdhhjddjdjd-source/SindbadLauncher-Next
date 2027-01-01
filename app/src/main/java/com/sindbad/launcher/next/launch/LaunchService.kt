package com.sindbad.launcher.next.launch

import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.util.Log
import java.io.File
import com.sindbad.engine.exec.LaunchRun
import com.sindbad.engine.exec.NativeBridge
import com.sindbad.engine.exec.VmLauncher
import com.sindbad.launcher.next.data.LaunchAttempt
import com.sindbad.launcher.next.data.LaunchLog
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

        if (intent?.getStringExtra(LaunchProtocol.EXTRA_MODE) == LaunchProtocol.MODE_SELF_CHECK) {
            Thread({ selfCheck(planJson, instance, startId) }, "sindbad-selfcheck").start()
            return START_NOT_STICKY
        }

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

            // The stdio redirect, in the same guard as the load and before the engine
            // runs. One path for the whole launch: the same function the plan uses, so
            // the file the card reports is the file this writes.
            try {
                val log = LaunchProtocol.logPath(this, instance)
                log.parentFile?.mkdirs()
                LaunchLog.open(this, planJson, log.path)
                if (NativeBridge.redirectStdio(log.path)) {
                    val size = if (log.isFile) log.length() else -1L
                    LaunchAttempt.record(
                        this,
                        instance,
                        stage = LaunchRun.Stage.STARTING,
                        step = "log ${log.path} exists=${log.isFile} size=$size",
                    )
                    LaunchLog.note(log.path, "stdio capture on, this process")
                } else {
                    finish(
                        instance,
                        refused("the launch log could not be opened, so a failure could not be reported: ${log.path}"),
                        startId,
                    )
                    return@Thread
                }
            } catch (error: Throwable) {
                Log.e(TAG, "the stdio redirect failed: ${error.message}", error)
                finish(
                    instance,
                    refused("the launch log could not be opened: ${error.message ?: error}"),
                    startId,
                )
                return@Thread
            }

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

    /**
     * Starts the chosen runtime with the smallest invocation there is, through the same
     * JLI entry the launch uses, in this process, with the same stdio capture.
     *
     * It answers "can this runtime start here" on its own: no classpath, no arguments
     * from the plan, no renderer. If it fails, the launch is refused with the runtime's
     * own first line rather than a stage number, and the next round is about the runtime
     * instead of about the launch.
     */
    private fun selfCheck(planJson: String, instance: String, startId: Int) {
        // The same file the launch writes to, appended: the header below says who is
        // writing, so a reader sees the self-check's output and then the launch's, in the
        // order they happened, instead of two files that each look complete.
        val log = LaunchProtocol.logPath(this, instance)
        try {
            if (NativeBridge.ensureLoaded() != null) {
                LaunchProtocol.writeSelfCheck(this, LaunchProtocol.SelfCheck(false, null, "the launch native library did not load"))
                return
            }
            log.parentFile?.mkdirs()
            log.parentFile?.mkdirs()
            log.appendText("--- sindbad: runtime self-check, before the launch\n")
            NativeBridge.redirectStdio(log.path)
            val java = org.json.JSONObject(planJson).optJSONObject("java")
            val home = java?.optString("home").orEmpty()
            val binary = File(File(home, "bin"), "java").path
            LaunchLog.note(log.path, "running $binary -version -XshowSettings:properties")
            val code = VmLauncher.launchJVM(
                arrayOf(binary, "-version", "-XshowSettings:properties"),
            )
            LaunchLog.note(log.path, "the runtime returned $code")
            LaunchProtocol.writeSelfCheck(
                this,
                LaunchProtocol.SelfCheck(ok = code == 0, exitCode = code, firstLine = firstComplaint(log)),
            )
        } catch (error: Throwable) {
            LaunchLog.note(log.path, "the self-check threw: ${error.message ?: error}")
            LaunchProtocol.writeSelfCheck(
                this,
                LaunchProtocol.SelfCheck(false, null, error.message ?: error.toString()),
            )
        } finally {
            stopSelf(startId)
        }
    }

    /** The first line the runtime wrote that is not one of ours. */
    private fun firstComplaint(log: File): String = runCatching {
        log.readLines().firstOrNull { it.isNotBlank() && !it.startsWith("--- sindbad:") }.orEmpty()
    }.getOrDefault("")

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
