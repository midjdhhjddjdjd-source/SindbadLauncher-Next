package com.sindbad.launcher.next.data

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
 * The binding is what makes the second case visible: when the child's process
 * goes, the service connection drops, and that is the signal to look for a
 * result instead of waiting for one that will never come.
 */
class LaunchClient(private val context: Context) {

    fun launch(planJson: String, instanceId: String, onFinished: (LaunchResult) -> Unit) {
        LaunchProtocol.clearResult(context)
        val intent = Intent(context, LaunchService::class.java)
            .putExtra(LaunchProtocol.EXTRA_PLAN, planJson)
            .putExtra(LaunchProtocol.EXTRA_INSTANCE, instanceId)

        var delivered = false
        var connection: ServiceConnection? = null
        val main = Handler(Looper.getMainLooper())

        fun deliver(result: LaunchResult) {
            if (delivered) return
            delivered = true
            connection?.let { bound -> runCatching { context.unbindService(bound) } }
            onFinished(result)
        }

        // A result the child wrote is the answer; without one, the attempt record
        // is what the child had reached when it went.
        fun settle() {
            val result = LaunchProtocol.readResult(context)
                ?: LaunchProtocol.diedResult(context, instanceId)
            deliver(result)
        }

        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, binder: IBinder?) = Unit

            override fun onServiceDisconnected(name: ComponentName?) {
                Log.i(TAG, "the launch process ended")
                main.post { settle() }
            }
        }
        connection = conn

        val bound = runCatching {
            context.bindService(intent, conn, Context.BIND_AUTO_CREATE)
        }.getOrDefault(false)
        if (!bound) {
            Log.w(TAG, "could not bind to the launch process")
            settle()
            return
        }
        context.startService(intent)

        // The child stops itself when it has written a result, which does not drop
        // the connection, so the file is also watched directly. The deadline is a
        // backstop for a launch that never ends at all.
        val deadline = System.currentTimeMillis() + TIMEOUT_MS
        val poll = object : Runnable {
            override fun run() {
                if (delivered) return
                if (LaunchProtocol.resultFile(context).isFile) {
                    settle()
                    return
                }
                if (System.currentTimeMillis() > deadline) {
                    Log.w(TAG, "the launch process did not answer in time")
                    settle()
                    return
                }
                main.postDelayed(this, POLL_MS)
            }
        }
        main.postDelayed(poll, POLL_MS)
    }

    companion object {
        private const val TAG = "SindbadLaunch"
        private const val POLL_MS = 400L
        private const val TIMEOUT_MS = 15 * 60 * 1000L
    }
}
