package com.sindbad.launcher.next.data

import com.sindbad.launcher.next.game.BridgeInput
import com.sindbad.launcher.next.game.ControlInput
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
        val keys = mutableListOf<Triple<Int, Int, Boolean>>()
        val cursors = mutableListOf<Pair<Int, Int>>()
        override fun sendKey(char: Int, keycode: Int, down: Boolean) {
            keys += Triple(char, keycode, down)
        }
        override fun sendCursor(x: Int, y: Int) {
            cursors += x to y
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
}
