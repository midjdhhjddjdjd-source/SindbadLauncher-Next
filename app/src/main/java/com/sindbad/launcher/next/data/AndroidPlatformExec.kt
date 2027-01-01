package com.sindbad.launcher.next.data

import android.content.Context
import android.system.Os
import com.sindbad.engine.exec.NativeBridge
import com.sindbad.engine.exec.PlatformExec
import com.sindbad.engine.exec.VmLauncher
import java.io.File

/**
 * The Android side of the launch sequence.
 *
 * Everything here is a call into the engine's native library or a platform call;
 * nothing decides anything. The two handles the plan can ask for are
 * `DALVIK_JAVAVM`, which is the live JavaVM pointer, and `DALVIK_APPLICATION`,
 * which this build has no way to produce: the bridge hands out a JavaVM pointer
 * and a string for a jobject, not a global-reference address. A plan that asks
 * for the second therefore gets the engine's refusal naming it, which is the
 * honest answer rather than an invented pointer.
 */
class AndroidPlatformExec(private val context: Context) : PlatformExec {

    override fun setEnv(key: String, value: String) {
        Os.setenv(key, value, true)
    }

    override fun bindRuntimeHandle(key: String): String? = when (key) {
        "DALVIK_JAVAVM" -> NativeBridge.getJavaVMPointer().toString()
        else -> null
    }

    override fun chdir(path: String) {
        val result = NativeBridge.chdir(path)
        if (result != 0) {
            throw IllegalStateException("chdir to $path failed with $result")
        }
    }

    override fun setLdLibraryPath(path: String) {
        NativeBridge.setLdLibraryPath(path)
    }

    override fun dlopen(path: String): String? = NativeBridge.dlopen(path)

    override fun listSharedLibraries(dir: String): List<String> {
        val root = File(dir)
        if (!root.isDirectory) return emptyList()
        return root.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".so") }
            .map { it.absolutePath }
            .sorted()
            .toList()
    }

    override fun launchJvm(args: Array<String>): Int = VmLauncher.launchJVM(args)

    override fun lastExitWasSignal(): Boolean = AndroidExitTrap.lastWasSignal()
}
