package com.sindbad.launcher.next.game

import android.os.Bundle
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity

/**
 * The game's own activity, in the `:game` process.
 *
 * A window cannot live in a service: EGL needs a Surface, and a Surface needs a window,
 * which is why the launch's visible half is an activity and the service keeps only the
 * notification. This is the port of 10.8.11's VMActivity, and it is deliberately small
 * so far: it hosts the surface and the touch, and it loads the native window libraries by
 * constructing the views that touch [com.movtery.zalithlauncher.bridge.ZLBridge].
 *
 * NOT WIRED YET, in this order:
 *  1. the JVM start moves here from the service, so the runtime begins with a Surface
 *     already in place - the old tree's rule was that nothing draws before the window;
 *  2. the pre-frame exit rule: if the game process ends before a frame is marked, the
 *     reason is the renderer, and the person is told that instead of seeing black;
 *  3. the no-frame deadline: a launch that has not drawn in N seconds is reported as a
 *     failed renderer, not left spinning forever.
 */
class GameActivity : ComponentActivity() {

    private lateinit var surface: GameSurfaceView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        surface = GameSurfaceView(this)
        setContentView(
            surface,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
    }
}
