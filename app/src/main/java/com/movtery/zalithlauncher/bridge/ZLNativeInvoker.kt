package com.movtery.zalithlauncher.bridge

/**
 * The class the native exit trap calls by name (`ZLNativeInvoker.jvmExit(IZ)V`).
 *
 * The trap is installed in C, which looks the class and method up by their string names,
 * so this class has to stay at this path with this signature even though nothing in
 * Kotlin calls it. It reports the JVM's exit code and whether it was a crash back to the
 * app's launch record, which is how a dead launch is told apart from a refused one.
 */
object ZLNativeInvoker {

    @JvmStatic
    fun jvmExit(code: Int, isCrash: Boolean) {
        JvmExitListener.onJvmExit(code, isCrash)
    }
}

/** What the app installs to hear about the JVM's exit from the native side. */
interface JvmExitListener {
    companion object {
        @Volatile
        var current: ((code: Int, isCrash: Boolean) -> Unit)? = null

        fun onJvmExit(code: Int, isCrash: Boolean) {
            current?.invoke(code, isCrash)
        }
    }
}
