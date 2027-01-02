/*
 * Adapter, not their file.
 *
 * Their game/sdl/SdlBridge.kt imports `isGamepadDevice` from their
 * ui.control.gamepad package. Their file (GamepadEvents.kt) is a 470-line control
 * event handler; only this one function is needed, and its body is theirs verbatim.
 */
package com.movtery.zalithlauncher.ui.control.gamepad

import android.view.InputDevice

fun InputDevice?.isGamepadDevice(): Boolean {
    if (this == null) return false
    return this.supportsSource(InputDevice.SOURCE_GAMEPAD) ||
            this.supportsSource(InputDevice.SOURCE_JOYSTICK)
}
