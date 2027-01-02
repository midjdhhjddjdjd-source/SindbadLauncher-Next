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
 * What is checked: the libraries a launch actually opens, by name, in `lib/`, `lib/server/` and
 * `lib/jli/`. Not every `.so` in the tree, and not a per-architecture subtree that exists under
 * another name. Two reasons, both learned the hard way:
 *
 *  - the jre25 x86_64 archive carries an AArch64 `lib/libawt_xawt.so`, and no launch path opens
 *    it: the plan's own named libraries are libawt and libawt_headless, and the X11 backend is
 *    not used by the cacio toolkit this launcher starts. Refusing on it would refuse an x86_64
 *    emulator that works.
 *  - a wrong-arch library outside this set is the sweep's business: the executor records a
 *    skipped library and the run goes on (LaunchPlanExecutor, "Recorded, not fatal").
 *
 * A check that refuses on a file nothing loads is a check that refuses working devices, which is
 * the one failure mode this must not have.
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

    /** The directories the runtime's own loader resolves from, top level only. */
    val CHECKED_DIRECTORIES = listOf("lib", "lib/server", "lib/jli")

    /**
     * The libraries a launch opens, by name.
     *
     * From the plan's named list (`sindbad-plan`, the `libawt`/`libawt_headless` pair among them)
     * plus the runtime's own loader libraries. `libawt_xawt.so` is deliberately absent: it is the
     * X11 backend, this launcher starts AWT through cacio, and the jre25 x86_64 archive's copy of
     * it is an AArch64 binary that nothing opens.
     */
    val LOADED_LIBRARIES = setOf(
        "libjli.so",
        "libjvm.so",
        "libjava.so",
        "libverify.so",
        "libfreetype.so",
        "libnet.so",
        "libnio.so",
        "libzip.so",
        "libinstrument.so",
        "libawt.so",
        "libawt_headless.so",
    )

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
            val libraries = dir.listFiles { file ->
                file.isFile && file.name in LOADED_LIBRARIES
            } ?: continue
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
