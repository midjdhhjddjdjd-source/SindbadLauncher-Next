package com.sindbad.launcher.next.data

import com.movtery.layer_controller.data.ButtonPosition
import com.movtery.layer_controller.data.ButtonSize
import com.sindbad.launcher.next.game.ControlGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The numbers behind the overlay's hit test.
 *
 * A control drawn somewhere other than where it accepts touches, and a layer that eats what it
 * does not own, are the two failures that actually hurt. Neither needs a screen to catch: they
 * are arithmetic.
 */
class ControlGeometryTest {

    private val screenWidth = 2400
    private val screenHeight = 1080

    /** A 10% of screen width square, placed at the top-left corner. */
    private val corner = ControlGeometry.rectOf(
        position = ButtonPosition(0, 0),
        size = ButtonSize(
            type = ButtonSize.Type.Percentage,
            widthDp = 5f,
            heightDp = 5f,
            widthPercentage = 1000,
            heightPercentage = 1000,
            widthReference = ButtonSize.Reference.ScreenWidth,
            heightReference = ButtonSize.Reference.ScreenHeight,
        ),
        screenWidth = screenWidth,
        screenHeight = screenHeight,
    )

    @Test
    fun `a percentage control is a tenth of the screen at the top left`() {
        assertEquals(0f, corner.left, 0.01f)
        assertEquals(0f, corner.top, 0.01f)
        assertEquals(240f, corner.width, 0.01f)
        assertEquals(108f, corner.height, 0.01f)
    }

    @Test
    fun `the centre of a control claims the touch and just outside it does not`() {
        assertTrue(corner.contains(120f, 54f))
        // One pixel past the right edge and one past the bottom are outside: a hit test that
        // used <= would claim a control at the point where the next one starts.
        assertFalse(corner.contains(240f, 54f))
        assertFalse(corner.contains(120f, 108f))
        assertFalse(corner.contains(-1f, 54f))
    }

    @Test
    fun `a touch in the gap between two controls is claimed by neither`() {
        val right = ControlGeometry.rectOf(
            position = ButtonPosition(9000, 0),
            size = ButtonSize(
                type = ButtonSize.Type.Percentage,
                widthDp = 5f,
                heightDp = 5f,
                widthPercentage = 1000,
                heightPercentage = 1000,
                widthReference = ButtonSize.Reference.ScreenWidth,
                heightReference = ButtonSize.Reference.ScreenHeight,
            ),
            screenWidth = screenWidth,
            screenHeight = screenHeight,
        )
        // Both are on the top row; the middle of the screen is between them.
        assertFalse(ControlGeometry.claims(listOf(corner, right), screenWidth / 2f, 54f))
        assertTrue(ControlGeometry.claims(listOf(corner, right), 120f, 54f))
        assertTrue(ControlGeometry.claims(listOf(corner, right), right.left + 1f, 54f))
    }

    @Test
    fun `the real default layout's controls become rectangles and a hidden layer claims nothing`() {
        // The fixture is 10.8.11's own assets/default_layout.json, not a hand-written one: a
        // synthetic layout would test my idea of the schema rather than the schema.
        val json = javaClass.classLoader!!.getResourceAsStream("default_layout.json")!!
            .bufferedReader().readText()
        val layout = com.movtery.layer_controller.layout.loadLayoutFromString(json)
        val rects = ControlGeometry.rectsOf(layout, screenWidth, screenHeight)
        assertTrue("the default layout should place controls", rects.isNotEmpty())
        val first = rects.first()
        assertTrue(ControlGeometry.claims(rects, first.left + 1f, first.top + 1f))

        // A hidden layer draws nothing, so it must claim nothing either.
        val hidden = layout.copy(layers = layout.layers.map { it.copy(hide = true) })
        assertTrue(ControlGeometry.rectsOf(hidden, screenWidth, screenHeight).isEmpty())
    }

    @Test
    fun `a control sized in dp is the same physical size at any screen size`() {
        val size = ButtonSize(
            type = ButtonSize.Type.Dp,
            widthDp = 48f,
            heightDp = 48f,
            widthPercentage = 100,
            heightPercentage = 100,
            widthReference = ButtonSize.Reference.ScreenWidth,
            heightReference = ButtonSize.Reference.ScreenHeight,
        )
        val small = ControlGeometry.rectOf(ButtonPosition(0, 0), size, 800, 600, density = 2f)
        val large = ControlGeometry.rectOf(ButtonPosition(0, 0), size, 2400, 1080, density = 2f)
        assertEquals(96f, small.width, 0.01f)
        assertEquals(96f, large.width, 0.01f)
    }
}
