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

    /** `EVENT_TYPE_CURSOR_POS`: where the pointer is, in screen pixels. */
    fun sendCursor(x: Int, y: Int)
}

/**
 * Turning a claimed touch into the events the game receives.
 *
 * The overlay's own hit test decides whether a touch is its; this decides what the game is
 * told when it is. Both are needed and neither implies the other.
 */
class ControlInput(private val bridge: BridgeInput) {

    /** A control that presses a key: down on touch down, up on release. */
    fun pressKey(keycode: Int, char: Int, down: Boolean) {
        bridge.sendKey(char, keycode, down)
    }

    /** A control that moves the pointer, such as the mouse or a joystick. */
    fun movePointer(x: Float, y: Float) {
        bridge.sendCursor(x.toInt(), y.toInt())
    }
}
