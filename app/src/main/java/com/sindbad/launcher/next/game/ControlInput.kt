package com.sindbad.launcher.next.game

/**
 * The bridge's input events, as the overlay sends them.
 *
 * A control does not "tell the overlay it was pressed": it produces one of the bridge's own
 * events, with the numbers the game will actually receive. That distinction is why this exists
 * as a seam with a fake in the tests: asserting that the overlay called something is a test
 * that passes while the game receives nothing, which is the mistake this project has already
 * paid for once with a property that was never on the command line.
 */
interface BridgeInput {
    /** `EVENT_TYPE_KEY`: a key going down (state 1) or up (state 0). */
    fun sendKey(char: Int, keycode: Int, down: Boolean)

    /** `EVENT_TYPE_CURSOR_POS`: where the pointer is, in the game window's pixels. */
    fun sendCursor(x: Int, y: Int)

    /** `EVENT_TYPE_MOUSE_BUTTON`: an AWT button mask, going down or up. */
    fun sendButton(awtButton: Int, down: Boolean)
}

/**
 * Screen pixels to the pixels the game's window actually has.
 *
 * This is the conversion that decides whether a tap lands where the control was drawn, and it
 * is deliberately one named place. The overlay places controls on the screen; the game draws
 * into a window that may be smaller than the screen (10.8.11 sizes the JVM window at 0.8 of the
 * screen and sends pointer positions multiplied by the same 0.8, and sizes the game window from
 * the instance's resolution ratio). Sending screen pixels into that field puts every tap
 * somewhere other than the control, with geometry that still looks perfect.
 *
 * [ratio] is the game window's size as a fraction of the screen: 1.0 when the window is the
 * whole screen.
 */
class GameViewport(
    private val ratio: Float = 1f,
    private val verticalRatio: Float = ratio,
) {

    companion object {
        /**
         * The ratio for a game surface [surfaceSide] pixels across on a screen [screenSide] wide.
         *
         * Read from the two things themselves rather than chosen: the surface is what the game
         * draws into, and its size is the only honest answer to how far a pointer position has to
         * be scaled. A zero on either side means the view is not measured yet, and the identity is
         * the safe answer there because a touch cannot have arrived on an unmeasured view.
         */
        fun ratioFor(screenSide: Int, surfaceSide: Int): Float =
            if (screenSide <= 0 || surfaceSide <= 0) 1f else surfaceSide.toFloat() / screenSide
    }

    /**
     * The point the game is told about, for a touch at ([x], [y]) in screen pixels.
     *
     * The two axes carry their own ratio because a surface is not always the same shape as the
     * screen: a letterboxed or pillarboxed window scales x and y differently, and one factor
     * used for both would be right along one axis and drift along the other.
     */
    fun point(x: Float, y: Float): Pair<Int, Int> =
        Pair((x * ratio).toInt(), (y * verticalRatio).toInt())
}

/**
 * Turning a claimed touch into the events the game receives.
 *
 * The overlay's own hit test decides whether a touch is its; this decides what the game is
 * told when it is. Both are needed and neither implies the other.
 */
class ControlInput(
    private val bridge: BridgeInput,
    private val viewport: GameViewport = GameViewport(),
) {

    /** A control that presses a key: down on touch down, up on release. */
    fun pressKey(keycode: Int, char: Int, down: Boolean) {
        bridge.sendKey(char, keycode, down)
    }

    /** The pointer moved to a control, in screen pixels. */
    fun movePointer(x: Float, y: Float) {
        val (px, py) = viewport.point(x, y)
        bridge.sendCursor(px, py)
    }

    /**
     * A tap on a control: move the pointer there, press, release.
     *
     * [during] is what happens while the button is held - a key for a key control, a repeat for
     * a held control - and the release is in a `finally` so that work which throws still ends
     * with the button up. A press with no release leaves the game holding a stuck button, which
     * is worse than the tap doing nothing.
     */
    fun tap(x: Float, y: Float, awtButton: Int = AWT_BUTTON1, during: () -> Unit = {}) {
        movePointer(x, y)
        bridge.sendButton(awtButton, true)
        try {
            during()
        } finally {
            bridge.sendButton(awtButton, false)
        }
    }

    companion object {
        /** `AWTInputEvent.BUTTON1_DOWN_MASK`: the left button, the one a tap means. */
        const val AWT_BUTTON1 = 1024
    }
}
