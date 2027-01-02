package com.sindbad.launcher.next.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * The runtime's libraries against the device's architecture, before the seal.
 *
 * The device run this exists for: an x86_64 emulator downloaded, installed and sealed the arm64
 * jre25, and the only sign was a warning about `lib/libawt_xawt.so`. These tests hold both
 * directions - a mismatched library refuses with the sentence a person can paste into an issue,
 * and the phone this actually ships to is not refused by a check that is too strict.
 */
class RuntimeAbiTest {

    private lateinit var root: File

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "runtime-abi-${System.nanoTime()}")
        root.mkdirs()
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    /** A file with a real ELF header: magic, class, endianness and an `e_machine`. */
    private fun elf(path: String, machine: Int, bigEndian: Boolean = false) {
        val file = File(root, path)
        file.parentFile?.mkdirs()
        val header = ByteArray(64)
        header[0] = 0x7F
        header[1] = 'E'.code.toByte()
        header[2] = 'L'.code.toByte()
        header[3] = 'F'.code.toByte()
        header[4] = 2 // 64-bit
        header[5] = if (bigEndian) 2 else 1
        if (bigEndian) {
            header[18] = ((machine shr 8) and 0xFF).toByte()
            header[19] = (machine and 0xFF).toByte()
        } else {
            header[18] = (machine and 0xFF).toByte()
            header[19] = ((machine shr 8) and 0xFF).toByte()
        }
        file.writeBytes(header)
    }

    @Test
    fun `the machine of a library is read from its header`() {
        elf("lib/libawt_xawt.so", 183)
        elf("lib/libjvm.so", 62)
        assertEquals(183, RuntimeAbi.machineOf(File(root, "lib/libawt_xawt.so")))
        assertEquals(62, RuntimeAbi.machineOf(File(root, "lib/libjvm.so")))
    }

    @Test
    fun `a file that is not ELF is not this check's business`() {
        val file = File(root, "lib/notes.so")
        file.parentFile.mkdirs()
        file.writeText("not a shared object")
        assertNull(RuntimeAbi.machineOf(file))
        assertNull(RuntimeAbi.mismatch(root, "arm64-v8a"))
    }

    @Test
    fun `an arm64 device with arm64 libraries passes`() {
        elf("lib/libjvm.so", 183)
        elf("lib/libawt_xawt.so", 183)
        elf("lib/server/libjvm.so", 183)
        assertNull(RuntimeAbi.mismatch(root, "arm64-v8a"))
        RuntimeAbi.requireUsable(root, "arm64-v8a")
    }

    @Test
    fun `an arm64 libawt_xawt beside working libraries is not a refusal`() {
        // The jre25 x86_64 archive ships exactly this: an AArch64 lib/libawt_xawt.so that no
        // launch path opens, because this launcher starts AWT through cacio and not the X11
        // backend. Refusing on it would refuse an x86_64 device that works.
        elf("lib/libjvm.so", 62)
        elf("lib/libawt_xawt.so", 183)
        assertNull(RuntimeAbi.mismatch(root, "x86_64"))
    }

    @Test
    fun `an x86_64 device with an arm64 library it loads refuses, naming the file and both architectures`() {
        elf("lib/libjvm.so", 62)
        elf("lib/libawt.so", 183)
        val problem = RuntimeAbi.mismatch(root, "x86_64")
        assertEquals("lib/libawt.so is AArch64 where this device is x86_64", problem)
        val thrown = runCatching { RuntimeAbi.requireUsable(root, "x86_64") }.exceptionOrNull()
        assertTrue("expected a refusal, got $thrown", thrown is java.io.IOException)
        assertTrue(thrown!!.message!!.contains("lib/libawt.so is AArch64"))
        assertTrue(thrown.message!!.contains("x86_64"))
    }

    @Test
    fun `a per-architecture subtree the runtime never loads is not checked`() {
        // A JRE that ships lib/aarch64/... beside lib/x86_64/... would otherwise refuse a device
        // that works: the loader resolves from the top-level lib/, not from those subtrees.
        elf("lib/libjvm.so", 62)
        elf("lib/aarch64/libjvm.so", 183)
        assertNull(RuntimeAbi.mismatch(root, "x86_64"))
    }

    @Test
    fun `a big-endian header is read the right way round`() {
        elf("lib/libjvm.so", 62, bigEndian = true)
        assertEquals(62, RuntimeAbi.machineOf(File(root, "lib/libjvm.so")))
    }
}
