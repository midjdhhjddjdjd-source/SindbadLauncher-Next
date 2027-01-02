package com.sindbad.launcher.next.game

import com.movtery.layer_controller.data.ButtonPosition
import com.movtery.layer_controller.data.ButtonSize

/**
 * Where a control is on the screen, in pixels, and whether a touch is on it.
 *
 * The layout engine draws with Compose, which places a widget at
 * `(screen - widget) * percentage` and sizes it from a percentage of the screen's width or
 * height (10,000 = 100%). This repeats that arithmetic in plain numbers so the answer the
 * touch path uses is the same answer the drawing path used, and so it can be checked without
 * a device: a control drawn somewhere other than where it accepts touches is the failure this
 * exists to prevent.
 *
 * Kept beside the engine rather than inside it because it is ours: the module's own composables
 * are what draw, and this is the hit test that has to agree with them.
 */
object ControlGeometry {

    data class Rect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        fun contains(x: Float, y: Float): Boolean =
            x >= left && x < right && y >= top && y < bottom

        val width: Float get() = right - left
        val height: Float get() = bottom - top
    }

    /**
     * The rectangle a control occupies on a screen of [screenWidth] x [screenHeight] pixels.
     *
     * [density] is only used by a size given in dp, which is the type a control uses when
     * somebody wants it the same physical size on every phone.
     */
    fun rectOf(
        position: ButtonPosition,
        size: ButtonSize,
        screenWidth: Int,
        screenHeight: Int,
        density: Float = 1f,
    ): Rect {
        val width = extentOf(size.type, size.widthDp, size.widthPercentage, size.widthReference, screenWidth, screenHeight, density)
        val height = extentOf(size.type, size.heightDp, size.heightPercentage, size.heightReference, screenWidth, screenHeight, density)
        val left = (screenWidth - width) * position.xPercentage()
        val top = (screenHeight - height) * position.yPercentage()
        return Rect(left, top, left + width, top + height)
    }

    private fun extentOf(
        type: ButtonSize.Type,
        dp: Float,
        percentage: Int,
        reference: ButtonSize.Reference,
        screenWidth: Int,
        screenHeight: Int,
        density: Float,
    ): Float = when (type) {
        ButtonSize.Type.Percentage -> {
            val base = when (reference) {
                ButtonSize.Reference.ScreenWidth -> screenWidth.toFloat()
                ButtonSize.Reference.ScreenHeight -> screenHeight.toFloat()
            }
            base * (percentage / 10_000f)
        }
        // A dp size is a physical size: the screen's pixels are the density times it.
        else -> dp * density
    }

    /**
     * Every control on every visible layer, as rectangles.
     *
     * Hidden layers and text boxes are left out on purpose: a hidden layer draws nothing, and a
     * text box is not a button, so claiming a touch for either would be a layer that swallows
     * input it does not own.
     */
    fun rectsOf(
        layout: com.movtery.layer_controller.layout.ControlLayout,
        screenWidth: Int,
        screenHeight: Int,
        density: Float = 1f,
    ): List<Rect> = layout.layers
        .filterNot { it.hide }
        .flatMap { layer ->
            layer.normalButtons.map { button ->
                rectOf(button.position, button.buttonSize, screenWidth, screenHeight, density)
            } + layer.joystickButtons.map { joystick ->
                // A joystick is square and carries its own size fields rather than a ButtonSize.
                val size = ButtonSize(
                    type = joystick.sizeType,
                    widthDp = joystick.sizeDp,
                    heightDp = joystick.sizeDp,
                    widthPercentage = joystick.sizePercentage,
                    heightPercentage = joystick.sizePercentage,
                    widthReference = ButtonSize.Reference.ScreenHeight,
                    heightReference = ButtonSize.Reference.ScreenHeight,
                )
                rectOf(joystick.position, size, screenWidth, screenHeight, density)
            }
        }

    /** True when any of [rects] holds the point. A point in the gap between two is on none. */
    fun claims(rects: List<Rect>, x: Float, y: Float): Boolean = rects.any { it.contains(x, y) }
}
