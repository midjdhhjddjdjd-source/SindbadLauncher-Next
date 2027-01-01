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
    private val instanceId: String,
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
        // The app's own native directory goes first: the runtime asks for `openal` by bare
        // name, and so will the rest of the engine's libraries. Without it the loader finds
        // only what the plan names by absolute path.
        val appLibraries = context.applicationInfo.nativeLibraryDir
        val combined = if (path.isBlank()) appLibraries else appLibraries + ":" + path
        NativeBridge.setLdLibraryPath(combined)
    }

    /**
     * The loader's own words, plus whether the file was there at all. A missing
     * file and a library whose dependency is missing both fail here, and they
     * look identical without that second fact, which is what makes one device run
     * enough to tell them apart.
     */
    override fun dlopen(path: String): String? {
        // A bare name such as `openal` is what a library's own `dlopen` asks for, and the
        // loader's search path does not always cover the app's directory at that moment.
        // Resolving it here is cheaper than a run that fails on a name.
        val resolved = if (path.contains('/')) {
            path
        } else {
            val candidate = File(context.applicationInfo.nativeLibraryDir, "lib$path.so")
            if (candidate.isFile) candidate.path else path
        }
        val error = NativeBridge.dlopen(resolved) ?: return null
        val file = File(path)
        val present = if (file.isFile) "present, ${file.length()} bytes" else "not on disk"
        return "$error [$present]"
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
        // The last record before the JVM takes over: if it ends the process, this
        // is the line that says the launch got as far as starting.
        LaunchAttempt.record(
            context,
            instanceId,
            stage = com.sindbad.engine.exec.LaunchRun.Stage.STARTING,
            step = "calling the JVM launcher",
        )
        return VmLauncher.launchJVM(args)
    }

    override fun lastExitWasSignal(): Boolean = AndroidExitTrap.lastWasSignal()
}
