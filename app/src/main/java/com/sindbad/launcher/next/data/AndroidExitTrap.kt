package com.sindbad.launcher.next.data

import android.content.Context

/**
 * Where the native exit path reports what a launch came to.
 *
 * The native side finds this class by name and calls `onExit(IZ)` statically, so
 * the package, the class name, the method name and the signature are a contract
 * with `engine/native/exit_report.c`. If any of them drift, the report is simply
 * never delivered and the process ends through `_exit`, which looks like a
 * missing log rather than an error.
 *
 * `register` takes the Context because a class lookup from a thread the JVM did
 * not create cannot see app classes; holding the context from registration is
 * what lets the native find this class at exit time.
 */
class AndroidExitTrap {

    companion object {

        @Volatile
        private var registered = false

        @Volatile
        private var exitCode: Int? = null

        @Volatile
        private var fromSignal = false

        /** Registers the trap with the process. Called once, before the first launch. */
        @JvmStatic
        external fun register(context: Context)

        /** Called by the native exit path. Not called by app code. */
        @JvmStatic
        fun onExit(code: Int, isSignal: Boolean) {
            exitCode = code
            fromSignal = isSignal
        }

        fun ensureRegistered(context: Context) {
            if (registered) return
            registered = true
            register(context.applicationContext)
        }

        /** Clears the last report, so a new launch cannot inherit the previous one. */
        fun reset() {
            exitCode = null
            fromSignal = false
        }

        fun lastExitCode(): Int? = exitCode

        /**
         * Whether the process ended from a signal rather than an exit call. The
         * engine asks for this instead of assuming, which is what turns a crash
         * into a crash on the screen.
         */
        fun lastWasSignal(): Boolean = fromSignal
    }
}
