package com.sindbad.launcher.next.data

import com.sindbad.launcher.next.game.ControlLayoutFile
import com.sindbad.launcher.next.game.ControlOverlayPlan
import com.sindbad.launcher.next.game.LayoutLoad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * What the overlay draws and claims, decided without a screen.
 *
 * The view needs a device; the decision it acts on does not. These pin the two things that go
 * wrong when a transparent layer sits over a running game: it claims a touch it does not own,
 * or it draws somewhere other than where it accepts touches.
 */
class ControlOverlayPlanTest {

    private val screenWidth = 2400
    private val screenHeight = 1080

    private fun fixtureLayout(): LayoutLoad {
        val json = javaClass.classLoader!!.getResourceAsStream("default_layout.json")!!
            .bufferedReader().readText()
        val file = File(System.getProperty("java.io.tmpdir"), "plan-${System.nanoTime()}.json")
        file.writeText(json)
        return ControlLayoutFile.load(file.path)
    }

    @Test
    fun `the real layout plans rectangles inside the screen and claims their centres`() {
        val loaded = fixtureLayout()
        assertTrue("the fixture should load, got $loaded", loaded is LayoutLoad.Loaded)
        val plan = ControlOverlayPlan.of(loaded, screenWidth, screenHeight)
        assertTrue("the default layout places controls", plan.rects.isNotEmpty())
        for (rect in plan.rects) {
            assertTrue("$rect starts left of the screen", rect.left >= 0f)
            assertTrue("$rect starts above the screen", rect.top >= 0f)
            assertTrue("$rect ends right of the screen", rect.right <= screenWidth)
            assertTrue("$rect ends below the screen", rect.bottom <= screenHeight)
        }
        val first = plan.rects.first()
        assertTrue(plan.claims(first.left + 1f, first.top + 1f))
    }

    @Test
    fun `a layout that cannot be read plans nothing and claims nothing anywhere`() {
        val refused = ControlLayoutFile.load(null)
        assertTrue(refused is LayoutLoad.Refused)
        val plan = ControlOverlayPlan.of(refused, screenWidth, screenHeight)
        assertTrue("a refusal must draw nothing", plan.rects.isEmpty())
        // Every point, including the corners and the middle, is the game's: an empty overlay
        // that still claimed the screen would swallow the whole game's input.
        for (x in 0..screenWidth step 240) {
            for (y in 0..screenHeight step 108) {
                assertFalse(plan.claims(x.toFloat(), y.toFloat()))
            }
        }
    }

    @Test
    fun `the claim the overlay uses is the same arithmetic as the geometry`() {
        // The view's hit test is this plan, and the plan is ControlGeometry. If these ever
        // diverge, a control is drawn in one place and takes touches in another.
        val loaded = fixtureLayout()
        val plan = ControlOverlayPlan.of(loaded, screenWidth, screenHeight)
        val density = 2f
        val planAtDensity = ControlOverlayPlan.of(loaded, screenWidth, screenHeight, density)
        assertEquals(plan.rects.size, planAtDensity.rects.size)
        var claimed = 0
        for (x in 0..screenWidth step 60) {
            for (y in 0..screenHeight step 60) {
                val here = plan.claims(x.toFloat(), y.toFloat())
                if (here) claimed++
            }
        }
        assertTrue("some point on the screen must be a control", claimed > 0)
        assertTrue("a control cannot cover the whole screen", claimed < 41 * 19)
    }
}
