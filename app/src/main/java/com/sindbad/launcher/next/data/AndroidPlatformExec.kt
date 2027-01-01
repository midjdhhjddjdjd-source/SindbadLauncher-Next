package com.sindbad.launcher.next.data

import android.system.Os
import com.sindbad.engine.exec.PlatformExec
import java.io.File

/**
 * What this build can do of what the engine asks for.
 *
 * The launch sequence wants three things Android does not give a plain app:
 * `chdir`, `dlopen` with global visibility, and a JVM launcher. Those live in the
 * engine's native bridge, which this build does not carry yet, so the honest
 * answer today is a refusal with the reason rather than a silent half-launch: the
 * engine asks for a runtime handle first, and a null there stops the sequence
 * before anything has been loaded or changed.
 */
class AndroidPlatformExec : PlatformExec {

    override fun setEnv(key: String, value: String) {
        Os.setenv(key, value, true)
    }

    /**
     * The handles the plan asks for (`DALVIK_JAVAVM` and the JavaVM/context pair
     * the JNI layer hands out) come from the native bridge. Without it there is
     * nothing to bind, and the engine turns that into a refusal that names the
     * handle.
     */
    override fun bindRuntimeHandle(key: String): String? = null

    override fun chdir(path: String) {
        throw UnsupportedOperationException(
            "this build cannot change the working directory to $path",
        )
    }

    override fun dlopen(path: String) {
        throw UnsupportedOperationException("this build cannot dlopen $path")
    }

    override fun listSharedLibraries(dir: String): List<String> {
        val root = File(dir)
        if (!root.isDirectory) return emptyList()
        return root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".so") }
            .map { it.absolutePath }
            .sorted()
            .toList()
    }

    override fun launchJvm(args: Array<String>): Int {
        throw UnsupportedOperationException("this build has no JVM launcher")
    }
}
