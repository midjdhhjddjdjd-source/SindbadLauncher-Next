/*
 * Adapter, not their file.
 *
 * Their game/sdl/SdlBridge.kt reads exactly one member of their ControlSettings
 * object: `ControlSettings.sdlAutoShowIme.flow.value`. Their real object is a
 * 225-line settings registry that imports their enums and control-layout models
 * (GamepadInputMode, GestureActionType, MouseControlMode, MouseTouchBlockMode,
 * JoystickMode, cursor hotspots). Porting it would drag in a feature that has no
 * port here. This exposes the one member with the shape their code expects.
 *
 * Their default for the setting is `true` (boolSetting("sdlAutoShowIme", true)).
 */
package com.movtery.zalithlauncher.setting

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object ControlSettings {
    class BoolFlag(initial: Boolean) {
        private val state = MutableStateFlow(initial)
        val flow: StateFlow<Boolean> = state.asStateFlow()
        fun set(value: Boolean) { state.value = value }
    }

    val sdlAutoShowIme = BoolFlag(true)
}
