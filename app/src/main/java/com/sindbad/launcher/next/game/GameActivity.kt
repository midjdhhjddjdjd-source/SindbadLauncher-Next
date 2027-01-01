package com.sindbad.launcher.next.game

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import com.sindbad.launcher.next.data.LaunchProtocol

/**
 * The game's own activity, in the `:game` process.
 *
 * A window cannot live in a service: EGL needs a Surface, and a Surface needs a window,
 * which is why the launch's visible half is an activity and the service keeps only the
 * notification. This is the port of 10.8.11's VMActivity, and it is deliberately small
 * so far: it hosts the surface and the touch, and it loads the native window libraries by
 * constructing the views that touch [com.movtery.zalithlauncher.bridge.ZLBridge].
 *
 * The window is what the launch waits for. [SurfaceGate] is written as soon as the
 * Surface is in the bridge's hands, and the launch screen starts the JVM only after it
 * reads that marker, so the runtime begins with somewhere to draw. This activity then
 * stays up for as long as the game does: it closes itself when the launch writes its
 * result, leaving the launch screen behind it to show the outcome.
 *
 * Still to come, in this order:
 *  1. the pre-frame exit rule: if the game process ends before a frame is marked, the
 *     reason is the renderer, and the person is told that instead of seeing black;
 *  2. the no-frame deadline: a launch that has not drawn in N seconds is reported as a
 *     failed renderer, not left spinning forever. The words for both are already in
 *     docs/window-failure-copy.md and in the strings.
 */
class GameActivity : ComponentActivity() {

    private lateinit var surface: GameSurfaceView
    private val handler = Handler(Looper.getMainLooper())
    private val watchForEnd = object : Runnable {
        override fun run() {
            // The launch writes its result when it ends; once it is there the window has
            // no reason to stay in front of the person.
            if (LaunchProtocol.readResult(this@GameActivity) != null) {
                finish()
                return
            }
            handler.postDelayed(this, 500)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        surface = GameSurfaceView(this) { onSurfaceReady() }
        setContentView(
            surface,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        handler.postDelayed(watchForEnd, 500)
    }

    private fun onSurfaceReady() {
        SurfaceGate.ready(this)
    }

    override fun onDestroy() {
        handler.removeCallbacks(watchForEnd)
        super.onDestroy()
    }
}
