package com.sindbad.launcher.next.data

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.sindbad.launcher.next.launch.LaunchService

/**
 * Starts a launch in the `:game` process and waits for its answer.
 *
 * Three ways it can end, and all three are ordinary results:
 *
 * - the child writes a result, which is a launch the card can render;
 * - the child dies without writing one, which is a launch that ended without
 *   saying why, and the stage record it was writing is what gets shown;
 * - the child never starts, which is the same case with no stage at all.
 *
 * Death is detected three ways, because any one of them can fail alone: the
 * service connection dropping, a binding dying, and a liveness poll that does not
 * depend on the connection at all. The deadline is only a backstop for a child
 * that is alive and silent, which a real launch is not, since it writes a stage
 * as it goes.
 */
class LaunchClient(private val context: Context) {

    /**
     * Runs the runtime self-check first, then the launch.
     *
     * The self-check is a separate process on purpose: it starts a JVM, and a JVM that
     * ends its process takes that process down. If it fails, the launch is refused with
     * the runtime's own first line, which is the difference between "the runtime cannot
     * start" and "the launch cannot start".
     */
    fun launch(planJson: String, instanceId: String, onFinished: (LaunchResult) -> Unit) {
        LaunchProtocol.clearResult(context)
        LaunchProtocol.clearSelfCheck(context)
        selfCheck(planJson, instanceId) { check ->
            if (check == null || !check.ok) {
                val reason = when {
                    check == null -> "the runtime self-check ended without an answer, so the runtime may not start on this device"
                    check.firstLine.isBlank() -> "the runtime could not start: it exited with code ${check.exitCode} and said nothing"
                    else -> "the runtime could not start: " + check.firstLine
                }
                onFinished(
                    LaunchResult(
                        kind = LaunchResult.Kind.REFUSED,
                        outcome = "",
                        exitCode = check?.exitCode,
                        reason = reason,
                        logPath = LaunchProtocol.logPath(context, instanceId).path,
                        stage = "SELF_CHECK",
                        runtimeName = null,
                        javaHome = null,
                    ),
                )
                return@selfCheck
            }
            startLaunch(planJson, instanceId, onFinished)
        }
    }

    /** Starts the runtime with `-version` in its own process and reports what it said. */
    private fun selfCheck(
        planJson: String,
        instanceId: String,
        onFinished: (LaunchProtocol.SelfCheck?) -> Unit,
    ) {
        val intent = Intent(context, LaunchService::class.java)
            .putExtra(LaunchProtocol.EXTRA_PLAN, planJson)
            .putExtra(LaunchProtocol.EXTRA_INSTANCE, instanceId)
            .putExtra(LaunchProtocol.EXTRA_MODE, LaunchProtocol.MODE_SELF_CHECK)
        val main = Handler(Looper.getMainLooper())
        var delivered = false
        val startedAt = System.currentTimeMillis()

        fun finish(check: LaunchProtocol.SelfCheck?) {
            if (delivered) return
            delivered = true
            runCatching { context.stopService(intent) }
            onFinished(check ?: LaunchProtocol.readSelfCheck(context))
        }

        runCatching { context.startService(intent) }
        val poll = object : Runnable {
            override fun run() {
                if (delivered) return
                LaunchProtocol.readSelfCheck(context)?.let { finish(it); return }
                if (!childAlive() || System.currentTimeMillis() - startedAt > SELF_CHECK_MS) {
                    finish(null)
                    return
                }
                main.postDelayed(this, 200L)
            }
        }
        main.postDelayed(poll, 200L)
    }

    private fun startLaunch(planJson: String, instanceId: String, onFinished: (LaunchResult) -> Unit) {
        val intent = Intent(context, LaunchService::class.java)
            .putExtra(LaunchProtocol.EXTRA_PLAN, planJson)
            .putExtra(LaunchProtocol.EXTRA_INSTANCE, instanceId)

        var delivered = false
        var connection: ServiceConnection? = null
        val main = Handler(Looper.getMainLooper())
        val startedAt = System.currentTimeMillis()

        fun deliver(result: LaunchResult) {
            if (delivered) return
            delivered = true
            // Unbind and stop together: a binding left open would restart a child
            // that has just died, and a crash loop on a phone is worse than a
            // failed launch.
            connection?.let { bound -> runCatching { context.unbindService(bound) } }
            runCatching { context.stopService(intent) }
            onFinished(result)
        }

        // A result the child wrote is the answer; without one, the attempt record
        // is what the child had reached when it went.
        fun settle() {
            val result = LaunchProtocol.readResult(context)
                ?: LaunchProtocol.diedResult(context, instanceId)
            deliver(result)
        }

        fun childGone() {
            Log.i(TAG, "the launch process is gone")
            main.post { settle() }
        }

        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) = Unit

            override fun onServiceDisconnected(name: ComponentName?) = childGone()

            override fun onBindingDied(name: ComponentName?) = childGone()
        }
        connection = conn

        val bound = runCatching {
            context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) {
            Log.w(TAG, "could not bind to the launch process")
        }
        runCatching { context.startService(intent) }

        // The poll is the detector that survives a connection that never happened:
        // a child that is not in the process list and wrote no result is a launch
        // that ended without one. The stall deadline covers a child that is alive
        // and silent, which a launch writing stages never is.
        val poll = object : Runnable {
            override fun run() {
                if (delivered) return
                if (LaunchProtocol.resultFile(context).isFile) {
                    settle()
                    return
                }
                val lastStageAt = LaunchAttempt.read(context)?.at ?: startedAt
                val silentFor = System.currentTimeMillis() - lastStageAt
                if (!childAlive()) {
                    childGone()
                    return
                }
                if (silentFor > STALL_MS) {
                    Log.w(TAG, "no stage progress for ${silentFor}ms")
                    settle()
                    return
                }
                main.postDelayed(this, POLL_MS)
            }
        }
        main.postDelayed(poll, POLL_MS)
    }

    /** Whether the `:game` process exists. Unknown answers true, so a doubt never ends a live launch. */
    private fun childAlive(): Boolean {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            ?: return true
        val processes = runCatching { manager.runningAppProcesses }.getOrNull() ?: return true
        if (processes.isEmpty()) return true
        val name = context.packageName + ":game"
        return processes.any { it.processName == name }
    }

    companion object {
        private const val TAG = "SindbadLaunch"
        private const val POLL_MS = 1_000L

        /** A runtime that has not answered `-version` in this long is not going to. */
        private const val SELF_CHECK_MS = 60_000L

        /** No stage for this long means the launch is not going anywhere. */
        private const val STALL_MS = 2 * 60 * 1000L
    }
}
