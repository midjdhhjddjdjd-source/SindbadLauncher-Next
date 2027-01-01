package com.movtery.zalithlauncher.bridge

import android.content.Context
import android.view.Surface

/**
 * The game window's Java side, at the package path the native code expects.
 *
 * The classes in `com.movtery.zalithlauncher` and `git.artdeell.mojoexec` exist because
 * the native libraries in `engine/native/window` are Sindbad 10.8.11's code taken whole:
 * their JNI entry points are bound by name to these packages, and renaming 54 exported
 * symbols would mean editing borrowed C that has been working for months. A shim class
 * at the old path costs nothing, keeps every symbol working, and leaves the rename
 * available later as one pass if it is ever worth it.
 *
 * These are the calls the old tree made from its game activity. They are not a public
 * API: nothing outside the :game process should touch them.
 */
object ZLBridge {

    init {
        // The window itself, then the SDL/exit hooks, which depend on it.
        System.loadLibrary("sindbad_window")
        System.loadLibrary("sindbad_exithook")
    }

    /** Hands EGL the Surface the game draws into, and tells it the window changed. */
    external fun setupBridgeWindow(surface: Surface)

    external fun releaseBridgeWindow()

    /** Touch, key, and pointer events, as the input bridge expects them. */
    external fun sendInputData(type: Int, i1: Int, i2: Int, i3: Int, i4: Int)

    /** One AWT frame into [outArray]; returns the pixels written. */
    external fun renderAWTScreenFrame(outArray: IntArray): Int

    external fun clipboardReceived(clipboardData: String?, clipboardDataMime: String?)

    external fun moveWindow(xoff: Int, yoff: Int)

    external fun initializeGameExitHook()

    /** Registers the context whose class loader answers the runtime's exit calls. */
    external fun setupExitMethod(context: Context)

    external fun setLdLibraryPath(ldLibraryPath: String)

    /** Loads a library by bare name into this process; true when it resolved. */
    external fun dlopen(name: String): Boolean

    /** The live JavaVM pointer the runtime reads, or 0 before the JVM exists. */
    external fun getJavaVMPointer(): Long

    external fun jObjectToString(obj: Any?): String?

    external fun chdir(path: String): Int
}
