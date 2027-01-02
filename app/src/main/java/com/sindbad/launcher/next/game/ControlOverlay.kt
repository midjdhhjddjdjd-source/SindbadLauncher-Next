package com.sindbad.launcher.next.game

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.widget.FrameLayout
import com.movtery.layer_controller.layout.ControlLayout
import com.movtery.layer_controller.layout.loadLayoutFromFile
import java.io.File

/** What a layout file turned out to be. */
sealed interface LayoutLoad {
    data class Loaded(val layout: ControlLayout) : LayoutLoad

    /** A path that is not a layout this build can read, with the reason. */
    data class Refused(val reason: String) : LayoutLoad
}

/**
 * Reading a control layout from the file an instance names.
 *
 * The format is the layout engine's, not ours: `loadLayoutFromFile` checks `editorVersion`,
 * runs the migration chain up to the current version, and throws for a file newer than this
 * build understands. Every throw is turned into a refusal here rather than allowed to reach
 * the game process, because a layout that cannot be read must leave the person with the
 * game's own controls, not with a crash before the window opens.
 */
object ControlLayoutFile {
    fun load(path: String?): LayoutLoad {
        if (path.isNullOrBlank()) return LayoutLoad.Refused("this instance names no control layout")
        val file = File(path)
        if (!file.isFile) return LayoutLoad.Refused("$path is not a file")
        return runCatching { LayoutLoad.Loaded(loadLayoutFromFile(file)) }
            .getOrElse { LayoutLoad.Refused("$path is not a layout this build can read: ${it.message}") }
    }
}

/**
 * The layer the controls are drawn on, and the reason it cannot eat a tap.
 *
 * A transparent view over a running game is the same shape as the seasonal-effects layer that
 * swallowed taps on the version list for a whole release: the view exists everywhere, so
 * unless it refuses input it becomes the thing that receives it. So this container is not
 * clickable, not focusable, and every touch handler answers only for the area one of its own
 * controls occupies. A touch anywhere else returns false from all three of
 * `dispatchTouchEvent`, `onInterceptTouchEvent` and `onTouchEvent`, which is what lets it
 * reach the game underneath.
 *
 * [claimsTouch] is the drawing layer's answer to "is there a control at this point". Until it
 * is wired the overlay claims nothing, which is the safe default: the game keeps its own
 * controls and nothing is swallowed.
 */
class ControlOverlayView(context: Context) : FrameLayout(context) {

    var claimsTouch: (Float, Float) -> Boolean = { _, _ -> false }

    /**
     * What happens when a touch is one of ours.
     *
     * The view decides nothing about the game: it reports the point in its own pixels and the
     * caller turns that into the bridge's events. Left null, a claimed touch does nothing, which
     * is the state this layer was in before dispatch existed.
     */
    var onClaimedTap: ((Float, Float) -> Unit)? = null

    /**
     * The rectangles this layer draws, from the same geometry the hit test uses.
     *
     * Drawing from [ControlGeometry] rather than from the layout engine's composables is
     * deliberate for now: the numbers that place a control and the numbers that accept a touch
     * are then the same numbers, which is the failure this whole layer exists to avoid. Styles,
     * text and the joystick's own rendering come next, from the engine.
     */
    var rects: List<ControlGeometry.Rect> = emptyList()
        set(value) {
            field = value
            invalidate()
        }

    private val fill = Paint().apply {
        color = Color.argb(90, 255, 255, 255)
        style = Paint.Style.FILL
        isAntiAlias = true
    }
    private val edge = Paint().apply {
        color = Color.argb(140, 255, 255, 255)
        style = Paint.Style.STROKE
        strokeWidth = 2f
        isAntiAlias = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val box = RectF()
        for (rect in rects) {
            box.set(rect.left, rect.top, rect.right, rect.bottom)
            canvas.drawRoundRect(box, 12f, 12f, fill)
            canvas.drawRoundRect(box, 12f, 12f, edge)
        }
    }

    init {
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        claimsTouch(event.x, event.y) && super.dispatchTouchEvent(event)

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        claimsTouch(event.x, event.y) && super.onInterceptTouchEvent(event)

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!claimsTouch(event.x, event.y)) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) onClaimedTap?.invoke(event.x, event.y)
        return true
    }
}

/**
 * What the overlay should draw and claim for a layout, decided away from the view.
 *
 * The view itself cannot be tested without a device, so the decision it acts on lives here:
 * a layout that could be read becomes rectangles, and a layout that could not becomes none.
 * Nothing else is a valid state - a layer that draws nothing must claim nothing, or it is the
 * layer that swallows taps for a whole release, which is the bug this port exists to not
 * repeat.
 */
data class ControlOverlayPlan(val rects: List<ControlGeometry.Rect>) {

    fun claims(x: Float, y: Float): Boolean = ControlGeometry.claims(rects, x, y)

    companion object {
        /**
         * The plan for [loaded] on a screen of [screenWidth] x [screenHeight] pixels.
         *
         * A refusal yields an empty plan rather than an exception or a default layout: the
         * person gets the game's own controls, and the reason is already carried in the
         * refusal for whoever asks.
         */
        fun of(
            loaded: LayoutLoad,
            screenWidth: Int,
            screenHeight: Int,
            density: Float = 1f,
        ): ControlOverlayPlan = when (loaded) {
            is LayoutLoad.Loaded -> ControlOverlayPlan(
                ControlGeometry.rectsOf(loaded.layout, screenWidth, screenHeight, density)
            )
            is LayoutLoad.Refused -> ControlOverlayPlan(emptyList())
        }
    }
}
