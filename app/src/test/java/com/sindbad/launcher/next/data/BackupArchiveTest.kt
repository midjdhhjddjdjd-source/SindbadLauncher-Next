package com.sindbad.launcher.next.data

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A backup is the one file in this app that arrives from somewhere else and then
 * writes a whole tree, so the tests are mostly about what a restore refuses.
 *
 * What it must do: keep the parts a person would lose and not the parts that can be
 * downloaded again; write them back where they came from; and refuse any entry that
 * would land outside the instance it is being restored into.
 */
class BackupArchiveTest {

    private lateinit var root: File
    private lateinit var instanceDir: File
    private lateinit var restored: File

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "backup-${System.nanoTime()}")
        instanceDir = File(root, "survival")
        restored = File(root, "restored")
        File(instanceDir, "minecraft/saves/World").mkdirs()
        File(instanceDir, "minecraft/mods").mkdirs()
        File(instanceDir, "minecraft/versions/26.4.1").mkdirs()
        File(instanceDir, "instance.json").writeText("""{"id":"survival","versionId":"26.4.1"}""")
        File(instanceDir, "minecraft/options.txt").writeText("fov:0.0")
        File(instanceDir, "minecraft/saves/World/level.dat").writeText("world")
        File(instanceDir, "minecraft/mods/sodium.jar").writeText("jar")
        // Not kept: these are downloaded again on any device.
        File(instanceDir, "minecraft/versions/26.4.1/26.4.1.jar").writeText("client")
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun backup(): ByteArray {
        val out = ByteArrayOutputStream()
        val result = BackupArchive.write(instanceDir, File(instanceDir, "minecraft"), "Survival", "26.4.1", out)
        assertTrue("write succeeded: $result", result is BackupResult.Done)
        return out.toByteArray()
    }

    private fun zipOf(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `a backup keeps what would be lost and not what can be downloaded`() {
        val bytes = backup()
        val result = BackupArchive.extract(ByteArrayInputStream(bytes), restored) {}
        assertTrue("extract succeeded: $result", result is BackupResult.Done)

        assertTrue(File(restored, "instance.json").isFile)
        assertTrue(File(restored, "minecraft/options.txt").isFile)
        assertTrue("the world is the point of the backup", File(restored, "minecraft/saves/World/level.dat").isFile)
        assertTrue(File(restored, "minecraft/mods/sodium.jar").isFile)
        assertFalse(
            "the client jar is downloadable and would triple the size",
            File(restored, "minecraft/versions/26.4.1/26.4.1.jar").exists(),
        )
    }

    @Test
    fun `the manifest says whose backup it is`() {
        val manifest = BackupArchive.manifest(ByteArrayInputStream(backup()))
        assertEquals(BackupArchive.SCHEMA, BackupArchive.schemaOf(manifest!!))
        assertEquals("Survival", BackupArchive.nameOf(manifest))
        assertEquals("26.4.1", BackupArchive.versionOf(manifest))
    }

    @Test
    fun `an archive that is not one of ours has no manifest`() {
        assertNull(BackupArchive.manifest(ByteArrayInputStream(zipOf(mapOf("notes.txt" to "hi")))))
        assertNull(BackupArchive.manifest(ByteArrayInputStream("not a zip".toByteArray())))
    }

    @Test
    fun `an entry that tries to leave the instance is refused and writes nothing`() {
        val hostile = zipOf(
            mapOf(
                "instance.json" to "{}",
                "../escape.txt" to "should never land",
            ),
        )
        val result = BackupArchive.extract(ByteArrayInputStream(hostile), restored) {}
        assertTrue(result is BackupResult.Invalid)
        assertFalse("nothing escaped the instance", File(root, "escape.txt").exists())
    }

    @Test
    fun `an absolute entry is refused`() {
        val hostile = zipOf(mapOf("/data/escape.txt" to "x"))
        assertTrue(BackupArchive.extract(ByteArrayInputStream(hostile), restored) {} is BackupResult.Invalid)
    }

    @Test
    fun `a path is accepted only when it is plain and relative`() {
        assertEquals("a/b.txt", BackupArchive.plainRelativePath("a/b.txt"))
        assertEquals("a/b.txt", BackupArchive.plainRelativePath(" a/b.txt "))
        assertNull(BackupArchive.plainRelativePath("../x"))
        assertNull(BackupArchive.plainRelativePath("/x"))
        assertNull(BackupArchive.plainRelativePath("a//b"))
        assertNull(BackupArchive.plainRelativePath("a\\b"))
        assertNull(BackupArchive.plainRelativePath("C:/x"))
        assertNull(BackupArchive.plainRelativePath("./a"))
        assertNull(BackupArchive.plainRelativePath(""))
    }

    @Test
    fun `a damaged archive fails rather than half restoring`() {
        val broken = backup().copyOfRange(0, 20)
        val result = BackupArchive.extract(ByteArrayInputStream(broken), restored) {}
        assertTrue(result is BackupResult.Failed || result is BackupResult.Invalid)
    }

    @Test
    fun `an archive whose first entry is not our manifest is refused`() {
        // A zip from somewhere else, and a backup of nothing, both land here. The refusal
        // has to come before the first file is written, not after.
        val foreign = zipOf(mapOf("readme.txt" to "hello"))
        assertTrue(BackupArchive.extract(ByteArrayInputStream(foreign), restored) {} is BackupResult.Invalid)
        assertFalse(File(restored, "readme.txt").exists())
    }

    @Test
    fun `an empty instance still makes a valid backup with a manifest`() {
        val empty = File(root, "empty")
        empty.mkdirs()
        val out = ByteArrayOutputStream()
        val result = BackupArchive.write(empty, File(empty, "minecraft"), "Empty", "26.4.1", out)
        assertEquals(0, (result as BackupResult.Done).files)
        val manifest = JSONObject(BackupArchive.manifest(ByteArrayInputStream(out.toByteArray()))!!.toString())
        assertEquals("Empty", manifest.getString("name"))
    }
}
