package com.movtery.zalithlauncher.game.launch

/**
 * OURS, not 10.8.11's. An adapter.
 *
 * A borrowed file names this class for the launch it thinks it is running. Our launch is
 * orchestrated by the Rust plan and executed by LaunchService, so there is nothing to
 * start from here; the members exist so the borrowed code compiles and does nothing.
 *
 * Keep this dumb. If a borrowed caller ever genuinely needs to start something, it goes
 * through our launch path, not through this class.
 */
object Launcher {
    @JvmStatic
    fun isLaunchRunning(): Boolean = false

    /** Their exit path. Ours ends the process by returning from the launch, not here. */
    @JvmStatic
    fun exit() = Unit

    @JvmStatic
    fun onExit(code: Int) = Unit

    /** Their callers open a path in the device's file UI. Ours does nothing here. */
    fun openPath(file: java.io.File) = Unit

    /**
     * Their callers set a callback for the JVM's exit. Our launch reports through
     * LaunchAttempt, so this is a name that exists and is never invoked from here.
     */
    val onExit: ((code: Int, isSignal: Boolean) -> Unit)? = null
}
