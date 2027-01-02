package com.sindbad.launcher.next.data

import com.sindbad.launcher.next.game.ControlLayoutFile
import com.sindbad.launcher.next.game.LayoutLoad
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Reading the layout an instance names, and refusing what cannot be read.
 *
 * The point of these is not the parser, which is the imported module's and is tested by it:
 * it is that a bad path, a foreign file and a layout from a newer build all come back as a
 * refusal the caller can act on, rather than as an exception in the game process.
 */
class ControlLayoutFileTest {

    private fun file(name: String, text: String): File =
        File(System.getProperty("java.io.tmpdir"), "layout-${System.nanoTime()}-$name")
            .apply { writeText(text) }

    @Test
    fun `a file that is not a whole layout is refused with the field it is missing`() {
        // A real old layout is migrated by the module's chain (Version.kt); what this pins is
        // the boundary we own: a file that does not parse comes back as a refusal naming the
        // field, not as an exception in the game process. A genuine v1 fixture needs the old
        // schema, which is in the 10.8.11 tree's assets and is the next test to add.
        val partial = file("partial.json", """{"editorVersion":1,"layers":[]}""")
        val refused = ControlLayoutFile.load(partial.path)
        assertTrue("expected a refusal, got $refused", refused is LayoutLoad.Refused)
        assertTrue((refused as LayoutLoad.Refused).reason.contains("info"))
    }

    @Test
    fun `a file without a version is refused`() {
        val foreign = file("foreign.json", """{"layers":[]}""")
        assertTrue(ControlLayoutFile.load(foreign.path) is LayoutLoad.Refused)
    }

    @Test
    fun `a path that is not a file is refused with the path in the reason`() {
        val missing = File(System.getProperty("java.io.tmpdir"), "no-such-layout-${System.nanoTime()}.json")
        val refused = ControlLayoutFile.load(missing.path)
        assertTrue(refused is LayoutLoad.Refused)
        assertTrue((refused as LayoutLoad.Refused).reason.contains(missing.path))
    }

    @Test
    fun `no path at all is refused`() {
        assertTrue(ControlLayoutFile.load(null) is LayoutLoad.Refused)
        assertTrue(ControlLayoutFile.load("  ") is LayoutLoad.Refused)
    }
}
