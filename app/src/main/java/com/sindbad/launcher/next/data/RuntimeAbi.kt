package com.sindbad.launcher.next.data

import java.io.File
import java.io.IOException

/**
 * Whether a runtime on this device can load its own libraries, checked before it is sealed.
 *
 * The seal is the commitment: after it the plan treats the runtime as usable. A sealed runtime
 * that cannot load is worse than no runtime at all, because the launch then fails somewhere much
 * less legible - a device run installed and sealed the arm64 jre25 on an x86_64 emulator and only
 * said, as a warning, "lib/libawt_xawt.so is AArch64 where this device is x86-64".
 *
 * The pack *selection* already consults the ABI (`RuntimePacks.forDevice`), so this exists for
 * the case selection cannot see: a shared archive that carries architecture-specific libraries
 * which the per-ABI archive does not override. Reading the ELF header of what actually landed is
 * the only check that covers it.
 *
 * What is checked, and why only this: the directories the runtime's own loader resolves from -
 * `lib/`, `lib/server/`, `lib/jli/` and `bin/`, each at the top level and not walked further. A
 * per-architecture subtree that exists under another name is never loaded by this runtime, and
 * refusing on it would refuse devices that work. That is the failure mode a strict check has to
 * avoid, since the phone this ships to is arm64.
 */
object RuntimeAbi {

    /** ELF `e_machine` values, by the name the message uses. */
    private val machineNames = mapOf(
        183 to "AArch64",
        62 to "x86-64",
        40 to "ARM",
        3 to "x86",
    )

    /** The `e_machine` a device reporting [abi] must have. */
    fun expectedMachine(abi: String): Int? = when (abi) {
        "arm64-v8a" -> 183
        "x86_64" -> 62
        "armeabi-v7a" -> 40
        "x86" -> 3
        else -> null
    }

    /** The directories whose libraries this runtime loads, top level only. */
    val CHECKED_DIRECTORIES = listOf("lib", "lib/server", "lib/jli", "bin")

    /**
     * The ELF `e_machine` of [file], or null when it is not an ELF file.
     *
     * A file that is not ELF is not this check's business: a `.so` name is a convention, and
     * refusing on a file that is not a shared object would refuse runtimes that work.
     */
    fun machineOf(file: File): Int? {
        val header = ByteArray(20)
        val read = runCatching {
            file.inputStream().use { input -> input.read(header) }
        }.getOrNull() ?: return null
        if (read < 20) return null
        if (header[0] != 0x7F.toByte() || header[1] != 'E'.code.toByte() ||
            header[2] != 'L'.code.toByte() || header[3] != 'F'.code.toByte()
        ) {
            return null
        }
        // ELF data encoding: 1 is little-endian, 2 is big-endian. e_machine is two bytes at 18.
        val littleEndian = header[5] == 1.toByte()
        val low = header[18].toInt() and 0xFF
        val high = header[19].toInt() and 0xFF
        return if (littleEndian) low or (high shl 8) else (low shl 8) or high
    }

    /**
     * The first library whose architecture does not match [abi], as the sentence to show, or
     * null when every library this runtime loads matches.
     */
    fun mismatch(root: File, abi: String): String? {
        val expected = expectedMachine(abi) ?: return null
        val expectedName = machineNames[expected] ?: return null
        for (directory in CHECKED_DIRECTORIES) {
            val dir = File(root, directory)
            if (!dir.isDirectory) continue
            val libraries = dir.listFiles { file -> file.isFile && file.name.endsWith(".so") }
                ?: continue
            for (library in libraries.sortedBy { it.name }) {
                val machine = machineOf(library) ?: continue
                if (machine == expected) continue
                val name = machineNames[machine] ?: "machine $machine"
                return "$directory/${library.name} is $name where this device is $abi"
            }
        }
        return null
    }

    /** Refuse rather than seal, when a library the runtime loads cannot run here. */
    fun requireUsable(root: File, abi: String) {
        val problem = mismatch(root, abi)
        if (problem != null) {
            throw IOException(
                "the runtime cannot run on this device: $problem. Install a runtime built for $abi.",
            )
        }
    }
}
