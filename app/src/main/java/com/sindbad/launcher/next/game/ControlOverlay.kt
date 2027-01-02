package com.sindbad.launcher.next.game

import android.content.Context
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

    init {
        isClickable = false
        isFocusable = false
        isFocusableInTouchMode = false
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean =
        claimsTouch(event.x, event.y) && super.dispatchTouchEvent(event)

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean =
        claimsTouch(event.x, event.y) && super.onInterceptTouchEvent(event)

    override fun onTouchEvent(event: MotionEvent): Boolean =
        claimsTouch(event.x, event.y) && super.onTouchEvent(event)
}
