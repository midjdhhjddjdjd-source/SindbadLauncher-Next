package com.sindbad.launcher.next.game

import com.movtery.zalithlauncher.bridge.ZLBridge

/**
 * [BridgeInput] as the bridge itself: the one place the overlay's events become `ZLBridge` calls.
 *
 * Everything above this line is testable against a recording fake; these four lines are the part
 * no unit test covers, because the other side is native. Keeping them alone in a file this small
 * is the point: the untested surface is exactly what is written here.
 *
 * `ZLBridge.sendKey(char, keycode, state)` takes state 1 for down and 0 for up, and
 * `sendMousePress` takes an AWT button mask with its own down flag. Both route to
 * `sendInputData(type, i1, i2, i3, i4)` in the bridge.
 */
class ZLBridgeInput : BridgeInput {

    override fun sendKey(char: Int, keycode: Int, down: Boolean) {
        ZLBridge.sendKey(char.toChar(), keycode, if (down) 1 else 0)
    }

    override fun sendCursor(x: Int, y: Int) {
        ZLBridge.sendMousePos(x, y)
    }

    override fun sendButton(awtButton: Int, down: Boolean) {
        ZLBridge.sendMousePress(awtButton, down)
    }
}
