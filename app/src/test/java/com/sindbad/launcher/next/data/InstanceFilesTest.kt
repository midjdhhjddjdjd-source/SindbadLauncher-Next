package com.sindbad.launcher.next.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.File

/**
 * The four folders, and the one thing in them that can go wrong quietly: an
 * import that writes outside the folder it was pointed at.
 *
 * A document picker can hand back a display name with a slash in it, and the
 * difference between "pack.zip" and "../../account/blob.bin" is the difference
 * between adding a resource pack and overwriting something the app depends on.
 */
class InstanceFilesTest {

    private lateinit var root: File
    private lateinit var files: InstanceFiles

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "sindbad-files-test-${System.nanoTime()}")
        root.mkdirs()
        files = InstanceFiles { instanceId -> File(root, instanceId) }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun bytes(text: String) = ByteArrayInputStream(text.toByteArray())

    @Test
    fun a_pack_is_written_inside_the_folder_it_was_picked_for() {
        val ok = files.importPack("inst", "resourcepacks", "pack.zip", bytes("zip"))
        assertTrue(ok)
        val written = File(File(File(root, "inst"), "resourcepacks"), "pack.zip")
        assertTrue(written.isFile)
        assertEquals("zip", written.readText())
    }

    @Test
    fun a_display_name_with_a_path_in_it_cannot_escape_the_folder() {
        val ok = files.importPack("inst", "resourcepacks", "../../account/blob.bin", bytes("x"))
        assertTrue(ok)
        assertFalse("nothing may be written outside the instance", File(root, "account/blob.bin").exists())
        val written = File(File(File(root, "inst"), "resourcepacks"), "blob.bin")
        assertTrue("the file lands under the folder with a plain name", written.isFile)
    }

    @Test
    fun a_name_that_is_only_dots_is_refused() {
        assertFalse(files.importPack("inst", "shaderpacks", "..", bytes("x")))
        assertFalse(files.importPack("inst", "shaderpacks", "", bytes("x")))
        assertFalse(files.importPack("inst", "shaderpacks", "   ", bytes("x")))
    }

    @Test
    fun worlds_lists_folders_and_not_the_loose_files_beside_them() {
        val saves = File(File(root, "inst"), "saves")
        File(saves, "world-a").mkdirs()
        File(saves, "world-b").mkdirs()
        File(saves, "notes.txt").writeText("not a world")

        val worlds = files.worlds("inst")
        assertEquals(2, worlds.size)
        assertTrue(worlds.all { it.isDirectory })
    }

    @Test
    fun screenshots_lists_png_files_newest_first() {
        val shots = File(File(root, "inst"), "screenshots")
        shots.mkdirs()
        val older = File(shots, "2026-12-01_10.00.00.png").apply { writeText("a") }
        val newer = File(shots, "2027-01-02_09.00.00.png").apply { writeText("b") }
        File(shots, "notes.txt").writeText("not a screenshot")
        older.setLastModified(1_000_000L)
        newer.setLastModified(2_000_000L)

        val listed = files.screenshots("inst")
        assertEquals(listOf("2027-01-02_09.00.00.png", "2026-12-01_10.00.00.png"), listed.map { it.name })
    }
}
