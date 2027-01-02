package com.sindbad.launcher.next.data

import com.sindbad.launcher.next.game.BridgeInput
import com.sindbad.launcher.next.game.ControlInput
import com.sindbad.launcher.next.game.GameViewport
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the game is actually told.
 *
 * The assertions are on the bridge's calls, not on the overlay: a test that the overlay handled
 * a touch passes while the game receives nothing, and this project has paid for that shape of
 * mistake once already.
 */
class ControlInputTest {

    private class RecordingBridge : BridgeInput {
        val events = mutableListOf<String>()
        val keys = mutableListOf<Triple<Int, Int, Boolean>>()
        val cursors = mutableListOf<Pair<Int, Int>>()
        val buttons = mutableListOf<Pair<Int, Boolean>>()
        var throwOnDown = false

        override fun sendKey(char: Int, keycode: Int, down: Boolean) {
            keys += Triple(char, keycode, down)
            events += "key $keycode $down"
        }

        override fun sendCursor(x: Int, y: Int) {
            cursors += x to y
            events += "cursor $x $y"
        }

        override fun sendButton(awtButton: Int, down: Boolean) {
            if (down && throwOnDown) throw IllegalStateException("bridge refused the press")
            buttons += awtButton to down
            events += "button $awtButton $down"
        }
    }

    @Test
    fun `a pressed control sends a key down and a release sends a key up`() {
        val bridge = RecordingBridge()
        val input = ControlInput(bridge)
        input.pressKey(keycode = 32, char = 32, down = true)
        input.pressKey(keycode = 32, char = 32, down = false)
        assertEquals(
            listOf(Triple(32, 32, true), Triple(32, 32, false)),
            bridge.keys,
        )
        assertTrue(bridge.cursors.isEmpty())
    }

    @Test
    fun `a pointer control sends the position the game receives, in pixels`() {
        val bridge = RecordingBridge()
        ControlInput(bridge).movePointer(120.6f, 54.2f)
        assertEquals(listOf(120 to 54), bridge.cursors)
        assertTrue(bridge.keys.isEmpty())
    }

    @Test
    fun `a tap is a cursor move, a press, then a release, in that order`() {
        val bridge = RecordingBridge()
        ControlInput(bridge).tap(120.4f, 54.9f)
        assertEquals(
            listOf(
                "cursor 120 54",
                "button 1024 true",
                "button 1024 false",
            ),
            bridge.events,
        )
    }

    @Test
    fun `the release arrives even when the work between press and release throws`() {
        val bridge = RecordingBridge()
        val input = ControlInput(bridge)
        var threw = false
        try {
            input.tap(10f, 20f) { throw IllegalStateException("a key control failed") }
        } catch (t: IllegalStateException) {
            threw = true
        }
        assertTrue("the failure should still reach the caller", threw)
        // A press with no release is a stuck button in the game, which is worse than no tap.
        assertEquals(
            listOf("cursor 10 20", "button 1024 true", "button 1024 false"),
            bridge.events,
        )
    }

    @Test
    fun `the position sent is the game window's pixels, not the screen's`() {
        // 10.8.11 sizes the JVM window at 0.8 of the screen and multiplies pointer positions by
        // the same 0.8 before sending them. A control at screen x=1000 therefore reaches the game
        // at 800, and sending 1000 would put every tap off its control.
        val bridge = RecordingBridge()
        ControlInput(bridge, GameViewport(0.8f)).tap(1000f, 500f)
        assertEquals(listOf(800 to 400), bridge.cursors)
        assertEquals(
            listOf("cursor 800 400", "button 1024 true", "button 1024 false"),
            bridge.events,
        )
    }

    @Test
    fun `the ratio comes from the surface against the screen, and an unmeasured view is identity`() {
        assertEquals(0.8f, GameViewport.ratioFor(screenSide = 1000, surfaceSide = 800), 0.0001f)
        assertEquals(1f, GameViewport.ratioFor(screenSide = 2400, surfaceSide = 2400), 0.0001f)
        assertEquals(1f, GameViewport.ratioFor(screenSide = 0, surfaceSide = 800), 0.0001f)
        assertEquals(1f, GameViewport.ratioFor(screenSide = 1000, surfaceSide = 0), 0.0001f)
    }

    @Test
    fun `each axis is scaled by its own ratio`() {
        // A letterboxed window is not the same shape as the screen, so one factor for both axes
        // would land the tap on the wrong row of pixels while x stayed right.
        val bridge = RecordingBridge()
        ControlInput(bridge, GameViewport(ratio = 0.5f, verticalRatio = 0.25f)).tap(1000f, 800f)
        assertEquals(listOf(500 to 200), bridge.cursors)
    }
}
