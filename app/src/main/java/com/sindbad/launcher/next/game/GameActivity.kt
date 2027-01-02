package com.sindbad.launcher.next.game

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.view.WindowManager
import androidx.activity.ComponentActivity
import com.sindbad.launcher.next.R
import com.sindbad.launcher.next.data.InstanceStore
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
    private var overlay: ControlOverlayView? = null
    private var plan: ControlOverlayPlan = ControlOverlayPlan(emptyList())
    private var lastLayout: LayoutLoad? = null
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
        // The window's libraries load on first touch of the bridge class. When they
        // cannot, the launch is over before it began, and the person is told which
        // library rather than watching the app disappear.
        val loadError = com.movtery.zalithlauncher.bridge.ZLBridge.loadError
        if (loadError != null) {
            setContentView(
                android.widget.TextView(this).apply {
                    text = getString(R.string.bridge_load_body, loadError)
                    setPadding(48, 96, 48, 48)
                    textSize = 16f
                },
            )
            SurfaceGate.clear(this)
            return
        }
        surface = GameSurfaceView(this) { onSurfaceReady() }
        // The surface and the control layer live in one container: the overlay is a sibling
        // drawn on top, and it claims a touch only where one of its own controls is. The
        // instance's layout is read here, in the game process, because the path is carried by
        // the plan and this is the process that draws.
        val container = android.widget.FrameLayout(this)
        container.addView(
            surface,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        overlay = ControlOverlayView(this)
        container.addView(
            overlay,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        setContentView(container)
        attachControls()
        handler.postDelayed(watchForEnd, 500)
    }

    /**
     * Reads the instance's control layout and puts it on the screen.
     *
     * A layout that cannot be read leaves the overlay claiming nothing, which is the game's own
     * controls rather than a layer that swallows taps. The rectangles come from
     * [ControlGeometry], the same numbers the hit test uses.
     */
    private fun attachControls() {
        val overlay = overlay ?: return
        val instanceId = intent?.getStringExtra(LaunchProtocol.EXTRA_INSTANCE) ?: return
        val config = runCatching { InstanceStore(this@GameActivity).config(instanceId) }.getOrNull()
        val layoutPath = config?.optJSONObject("settings")?.optString("controlLayout")
        val loaded = ControlLayoutFile.load(layoutPath)
        if (loaded !is LayoutLoad.Loaded) return
        lastLayout = loaded
        val metrics = resources.displayMetrics
        plan = ControlOverlayPlan.of(
            loaded,
            metrics.widthPixels,
            metrics.heightPixels,
            metrics.density,
        )
        overlay.rects = plan.rects
        // Fail closed: with no measured surface there is no honest ratio, so the overlay claims
        // nothing and every touch is the game's. A missing overlay looks like a missing overlay;
        // a guessed ratio looks like a broken one.
        overlay.claimsTouch = { x, y -> viewport() != null && plan.claims(x, y) }
        overlay.onClaimedTap = { x, y ->
            viewport()?.let { ControlInput(ZLBridgeInput(), it).tap(x, y) }
        }
        // Rotation, a resolution change or a resized window all move the ratio, so the plan is
        // recomputed whenever this layer is laid out again rather than captured once here.
        overlay.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> applyPlan() }
    }

    /**
     * The current conversion from screen pixels to the game's, or null when there is not one.
     *
     * Read from the surface and this layer every time it is asked: both change under us when the
     * window resizes or the device rotates.
     */
    private fun viewport(): GameViewport? {
        val overlay = overlay ?: return null
        val screenWidth = overlay.width
        val screenHeight = overlay.height
        val surfaceWidth = surface.width
        val surfaceHeight = surface.height
        if (screenWidth <= 0 || screenHeight <= 0 || surfaceWidth <= 0 || surfaceHeight <= 0) return null
        return GameViewport(
            ratio = GameViewport.ratioFor(screenWidth, surfaceWidth),
            verticalRatio = GameViewport.ratioFor(screenHeight, surfaceHeight),
        )
    }

    /** Re-places the controls for the size this layer has now. */
    private fun applyPlan() {
        val overlay = overlay ?: return
        val loaded = lastLayout ?: return
        val metrics = resources.displayMetrics
        plan = ControlOverlayPlan.of(loaded, metrics.widthPixels, metrics.heightPixels, metrics.density)
        overlay.rects = plan.rects
    }

    private fun onSurfaceReady() {
        SurfaceGate.ready(this)
    }

    override fun onDestroy() {
        handler.removeCallbacks(watchForEnd)
        super.onDestroy()
    }
}
