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
 * The mods folder: what is in it, and the three things a launcher does to it.
 *
 * Enabling is a rename, so the interesting cases are the ones a rename gets wrong:
 * a target name already taken, a name that tries to leave the folder, and a file
 * that is not a mod at all. A mod list that quietly overwrote one jar with another
 * would delete somebody's mod without asking.
 */
class ModFilesTest {

    private lateinit var root: File
    private lateinit var gameDir: File
    private lateinit var mods: ModFiles

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "mods-${System.nanoTime()}")
        gameDir = File(root, "survival/minecraft")
        File(gameDir, "mods").mkdirs()
        mods = ModFiles { gameDir }
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun mod(name: String, size: Int = 10) {
        File(File(gameDir, "mods"), name).writeBytes(ByteArray(size) { 1 })
    }

    @Test
    fun `the list is what the game would load, plus what it would not`() {
        mod("sodium.jar")
        mod("iris.jar.disabled")
        File(File(gameDir, "mods"), "readme.txt").writeText("not a mod")

        val listed = mods.list("survival")
        assertEquals(listOf("iris", "sodium"), listed.map { it.displayName })
        assertFalse("the disabled one is listed as off", listed.first { it.displayName == "iris" }.enabled)
        assertTrue(listed.first { it.displayName == "sodium" }.enabled)
    }

    @Test
    fun `disabling renames and enabling renames back`() {
        mod("sodium.jar")
        assertEquals(ModChange.Done, mods.setEnabled("survival", "sodium.jar", enabled = false))
        assertTrue(File(File(gameDir, "mods"), "sodium.jar.disabled").isFile)
        assertFalse(File(File(gameDir, "mods"), "sodium.jar").isFile)

        assertEquals(ModChange.Done, mods.setEnabled("survival", "sodium.jar.disabled", enabled = true))
        assertTrue(File(File(gameDir, "mods"), "sodium.jar").isFile)
        assertFalse(File(File(gameDir, "mods"), "sodium.jar.disabled").isFile)
    }

    @Test
    fun `a name already taken is refused, not overwritten`() {
        // Both a jar and its disabled twin on disk: the game would load the jar, and
        // enabling the other one must not silently replace it.
        mod("sodium.jar")
        mod("sodium.jar.disabled")
        assertEquals(ModChange.NameTaken, mods.setEnabled("survival", "sodium.jar.disabled", enabled = true))
        assertTrue("the enabled jar is untouched", File(File(gameDir, "mods"), "sodium.jar").isFile)
        assertTrue("the disabled one is still there", File(File(gameDir, "mods"), "sodium.jar.disabled").isFile)
    }

    @Test
    fun `a name cannot leave the folder`() {
        val outside = File(gameDir, "account/blob.jar")
        outside.parentFile?.mkdirs()
        outside.writeText("secret")

        // Changing or deleting a file is refused outright: the name is not a plain
        // file name, and nothing outside this folder is this screen's to touch.
        assertEquals(ModChange.Refused, mods.remove("survival", "../account/blob.jar"))
        assertEquals(ModChange.Refused, mods.setEnabled("survival", "../account/blob.jar", enabled = false))
        assertTrue("the file outside the folder is untouched", outside.isFile)

        // Adding is different and deliberately so: the picker's path is reduced to
        // its file name, so the copy lands inside the mods folder and the original
        // path is never written to.
        assertEquals(
            ModChange.Done,
            mods.add("survival", "../account/blob.jar", ByteArrayInputStream(ByteArray(1))),
        )
        assertTrue(File(File(gameDir, "mods"), "blob.jar").isFile)
        assertTrue("still nothing was written outside the folder", outside.isFile)
        assertEquals("secret", outside.readText())
    }

    @Test
    fun `a file that is gone is not found rather than refused`() {
        assertEquals(ModChange.NotFound, mods.remove("survival", "missing.jar"))
        assertEquals(ModChange.NotFound, mods.setEnabled("survival", "missing.jar", enabled = false))
    }

    @Test
    fun `adding a mod writes it, and refuses one that is already there`() {
        assertEquals(
            ModChange.Done,
            mods.add("survival", "create.jar", ByteArrayInputStream(ByteArray(7) { 2 })),
        )
        assertEquals(7L, File(File(gameDir, "mods"), "create.jar").length())

        assertEquals(
            ModChange.NameTaken,
            mods.add("survival", "create.jar", ByteArrayInputStream(ByteArray(7))),
        )
    }

    @Test
    fun `adding something that is not a jar is refused`() {
        assertEquals(
            ModChange.Refused,
            mods.add("survival", "notes.txt", ByteArrayInputStream("hello".toByteArray())),
        )
        assertFalse(File(File(gameDir, "mods"), "notes.txt").exists())
    }

    @Test
    fun `a picker's path is reduced to its file name`() {
        assertEquals(
            ModChange.Done,
            mods.add("survival", "content/downloads/sodium.jar", ByteArrayInputStream(ByteArray(3))),
        )
        assertTrue(File(File(gameDir, "mods"), "sodium.jar").isFile)
    }

    @Test
    fun `removing deletes exactly the named file`() {
        mod("sodium.jar")
        mod("iris.jar")
        assertEquals(ModChange.Done, mods.remove("survival", "sodium.jar"))
        assertFalse(File(File(gameDir, "mods"), "sodium.jar").exists())
        assertTrue("the other mod is untouched", File(File(gameDir, "mods"), "iris.jar").isFile)
    }

    @Test
    fun `a folder with no mods lists as empty rather than failing`() {
        File(gameDir, "mods").deleteRecursively()
        assertEquals(emptyList<ModEntry>(), mods.list("survival"))
    }

    @Test
    fun `a loader version is recognised by the id the loader gave it`() {
        assertTrue(ModFiles.looksLikeLoaderVersion("fabric-loader-0.20.1-26.4.1"))
        assertTrue(ModFiles.looksLikeLoaderVersion("quilt-loader-0.20.0-beta.9-26.4.1"))
        assertTrue(ModFiles.looksLikeLoaderVersion("neoforge-26.4.1.3-beta"))
        assertFalse("a plain game version is not a loader", ModFiles.looksLikeLoaderVersion("26.4.1"))
        assertFalse(ModFiles.looksLikeLoaderVersion("1.21.11"))
    }
}
