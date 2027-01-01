package com.movtery.zalithlauncher.bridge

/**
 * The runtime's log, at the package path the native code expects.
 *
 * `start` points the native recorder at the launch's log file; `append` is what the
 * runtime's own stdout goes through; `setListener` receives each line as it lands so a
 * screen can show it live. See the package comment in ZLBridge for why these classes
 * keep the old paths.
 */
object LoggerBridge {

    init {
        System.loadLibrary("sindbad_window")
    }

    external fun start(logPath: String)

    external fun append(text: String)

    external fun setListener(listener: Any?)
}
