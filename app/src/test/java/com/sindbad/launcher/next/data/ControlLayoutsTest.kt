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
 * The control layouts folder: what can be listed, imported and removed.
 *
 * The one rule worth guarding is that a file the engine would refuse never gets
 * saved: a photo picked by mistake, a name that would leave the folder, or a file
 * that is not JSON at all. The launcher does not know what a layout means, so it
 * checks the one thing it can and says so.
 */
class ControlLayoutsTest {

    private lateinit var root: File
    private lateinit var layouts: ControlLayouts

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "controls-${System.nanoTime()}")
        root.mkdirs()
        layouts = ControlLayouts(File(root, "controls"))
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun import(name: String, text: String) =
        layouts.import(name, ByteArrayInputStream(text.toByteArray()))

    @Test
    fun `an imported layout is listed with its path`() {
        assertEquals(LayoutSave.Done, import("thumbpad", """{"buttons":[]}"""))
        val listed = layouts.list()
        assertEquals(1, listed.size)
        assertEquals("thumbpad.json", listed[0].name)
        assertTrue("the path is what the plan carries", listed[0].path.endsWith("controls/thumbpad.json"))
    }

    @Test
    fun `a name that is not json is refused rather than saved`() {
        assertEquals(LayoutSave.Refused, import("notes", "this is not json"))
        assertTrue(layouts.list().isEmpty())
    }

    @Test
    fun `a name cannot leave the folder`() {
        // The path is stripped to a file name, the same rule the mods folder uses: a file
        // picked from anywhere lands inside this folder under its own name. What must not
        // happen is the write landing outside it, which is what the second assertion pins.
        assertEquals(LayoutSave.Done, import("../escape.json", """{"a":1}"""))
        assertFalse(File(root, "escape.json").exists())
        assertTrue(File(File(root, "controls"), "escape.json").isFile)
        // A name that is nothing but traversal is still refused: there is no file name in it.
        assertEquals(LayoutSave.Refused, import("..", """{"a":1}"""))
    }

    @Test
    fun `importing the same name twice does not overwrite the first`() {
        assertEquals(LayoutSave.Done, import("pad.json", """{"v":1}"""))
        assertEquals(LayoutSave.NameTaken, import("pad.json", """{"v":2}"""))
        assertEquals("""{"v":1}""", File(File(root, "controls"), "pad.json").readText())
    }

    @Test
    fun `a picker's path is reduced to its file name`() {
        assertEquals(LayoutSave.Done, import("content/downloads/pad.json", """{"v":1}"""))
        assertEquals(listOf("pad.json"), layouts.list().map { it.name })
    }

    @Test
    fun `only json files are listed`() {
        import("pad.json", """{"v":1}""")
        File(File(root, "controls"), "readme.txt").writeText("hello")
        assertEquals(listOf("pad.json"), layouts.list().map { it.name })
    }

    @Test
    fun `removing deletes one file and refuses a path`() {
        import("pad.json", """{"v":1}""")
        assertTrue(layouts.remove("pad.json"))
        assertTrue(layouts.list().isEmpty())
        assertFalse("a name that is a path is refused", layouts.remove("../pad.json"))
    }

    @Test
    fun `an empty folder lists as empty`() {
        assertEquals(emptyList<LayoutFile>(), layouts.list())
    }
}
