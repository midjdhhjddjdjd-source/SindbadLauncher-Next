package com.sindbad.launcher.next.data

import com.movtery.layer_controller.layout.ControlLayout
import com.movtery.layer_controller.layout.loadLayoutFromString
import com.sindbad.launcher.next.game.ControlGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The migration chain, walked at every editor version that can exist in the wild.
 *
 * What the shipped line actually contains, read from the repository's own tags rather than
 * assumed: `sindbad-7.0.0` through `sindbad-10.8.11` each ship
 * `ZalithLauncher/src/main/assets/default_layout.json`, and all of them are the same file
 * (sha256 a3dfd9fb...), `editorVersion: 12`, five layers. So there is exactly one real fixture
 * in the whole shipped history and it is the current version.
 *
 * That leaves the chain's lower links with nothing real to run against. They are exercised here
 * on the real file with its `editorVersion` rewritten down, which proves the link runs on real
 * content and that nothing is lost on the way - it does NOT prove a file written by that old
 * editor parses, because no such file has survived anywhere I can reach. The links that need a
 * real old file and do not have one:
 *
 *   1 -> 2  scales positions and percentage sizes by 10   UNTESTED, no v1 fixture exists
 *   2 -> 3  sets hideWhenMouse/hideWhenGamepad            UNTESTED, no v2 fixture exists
 *   3 -> 4  adds text alignment and bold/italic/underline UNTESTED, no v3 fixture exists
 *
 * Every tag checked, and what it holds, so the next person does not repeat the search:
 * sindbad-7.0.0, 8.0.0, 9.0.0, 10.8.0 ... 10.8.11 - all editorVersion 12, five layers, one hash.
 */
class ControlLayoutMigrationTest {

    private val screenWidth = 2400
    private val screenHeight = 1080

    private fun real(): String =
        javaClass.classLoader!!.getResourceAsStream("default_layout.json")!!
            .bufferedReader().readText()

    /** The real layout with only its version rewritten, to walk a link that has no fixture. */
    private fun realAtVersion(version: Int): String =
        real().replaceFirst("\"editorVersion\"\\s*:\\s*12".toRegex(), "\"editorVersion\": $version")

    private fun controls(layout: ControlLayout): Int = layout.layers.sumOf {
        it.normalButtons.size + it.joystickButtons.size + it.textBoxes.size
    }

    private fun rectsOf(layout: ControlLayout) =
        ControlGeometry.rectsOf(layout, screenWidth, screenHeight)

    @Test
    fun `the shipped layout loads at its own version with every control inside the screen`() {
        val layout = loadLayoutFromString(real())
        assertEquals(12, layout.editorVersion)
        assertEquals(5, layout.layers.size)
        val rects = rectsOf(layout)
        assertTrue("the shipped layout must place controls", rects.isNotEmpty())
        for (rect in rects) {
            assertTrue("$rect is left of the screen", rect.left >= 0f)
            assertTrue("$rect is above the screen", rect.top >= 0f)
            assertTrue("$rect runs past the screen", rect.right <= screenWidth && rect.bottom <= screenHeight)
        }
    }

    @Test
    fun `a layout one version old keeps every control and lands in the same places`() {
        // 11 -> 12 only raises the version, so the migrated result must be the current layout.
        val current = loadLayoutFromString(real())
        val migrated = loadLayoutFromString(realAtVersion(11))
        assertEquals(12, migrated.editorVersion)
        assertEquals(controls(current), controls(migrated))
        assertEquals(rectsOf(current).size, rectsOf(migrated).size)
        assertEquals(rectsOf(current), rectsOf(migrated))
    }

    @Test
    fun `a version 10 layout gets theme-aware styles and keeps its controls`() {
        val current = loadLayoutFromString(real())
        val migrated = loadLayoutFromString(realAtVersion(10))
        assertEquals(12, migrated.editorVersion)
        assertEquals(controls(current), controls(migrated))
        assertEquals(current.styles.size, migrated.styles.size)
        // 10 -> 11: an old layout has no theme flag, and the migration turns theme distinction on.
        for (style in migrated.styles) {
            assertFalse("every migrated style must ask for its theme", style.commonStyle)
        }
    }

    @Test
    fun `every version the chain accepts from 4 to 9 ends at the current one with its controls`() {
        val current = loadLayoutFromString(real())
        for (version in 4..9) {
            val migrated = loadLayoutFromString(realAtVersion(version))
            assertEquals("version $version", 12, migrated.editorVersion)
            assertEquals("version $version lost controls", controls(current), controls(migrated))
            assertTrue("version $version places no controls", rectsOf(migrated).isNotEmpty())
        }
    }

    @Test
    fun `a layout newer than this build is refused rather than half-read`() {
        val newer = realAtVersion(13)
        val refused = runCatching { loadLayoutFromString(newer) }
        assertTrue("a v13 layout must not load", refused.isFailure)
    }
}
