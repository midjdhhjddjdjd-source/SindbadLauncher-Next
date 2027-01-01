package com.movtery.zalithlauncher.game.sdl

/**
 * The SDL side of the window, at the package path the native code expects.
 *
 * Only the versions that render through SDL reach this; the GLFW path does not. The
 * controller subsystems and the on-screen text input are the two things the old tree
 * asked the native side to arrange.
 */
object SdlBridge {

    init {
        System.loadLibrary("sindbad_window")
    }

    external fun initializeControllerSubsystems()

    external fun isSdlRenderActive(): Boolean

    external fun setNativeTextInputActive(active: Boolean)

    external fun isNativeTextInputActive(): Boolean
}
