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
class AndroidPlatformExec(
    private val context: Context,
    private val instanceId: String = "",
) : PlatformExec {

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

    /**
     * The loader's own words, plus whether the file was there at all. A missing
     * file and a library whose dependency is missing both fail here, and they
     * look identical without that second fact, which is what makes one device run
     * enough to tell them apart.
     */
    override fun dlopen(path: String): String? {
        val error = NativeBridge.dlopen(path) ?: return null
        val file = File(path)
        val present = if (file.isFile) "present, ${file.length()} bytes" else "not on disk"
        return "$error [$present]"
    }

    /**
     * Loads a library the app ships by its bare name. `System.loadLibrary` resolves it
     * through the classloader, so it works when the natives sit inside the APK as well as
     * when they were extracted.
     */
    override fun loadShippedLibrary(name: String): String? = try {
        System.loadLibrary(name)
        null
    } catch (error: UnsatisfiedLinkError) {
        error.message ?: error.toString()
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

    /**
     * The record is written here, on the line before the JVM starts, and not left to the
     * stage callback alone: the callback fires in the same instant, and the file has to
     * be on disk before a process that can end without warning takes over.
     */
    override fun beforeJvmStart() {
        if (instanceId.isBlank()) return
        LaunchAttempt.record(
            context,
            instanceId,
            stage = com.sindbad.engine.exec.LaunchRun.Stage.STARTING,
            step = "entering the JVM",
        )
    }

    override fun launchJvm(args: Array<String>): Int = VmLauncher.launchJVM(args)

    override fun lastExitWasSignal(): Boolean = AndroidExitTrap.lastWasSignal()
}
