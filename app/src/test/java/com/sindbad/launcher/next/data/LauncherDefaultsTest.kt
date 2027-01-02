package com.sindbad.launcher.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Three values, three levels, one order: the instance wins, the launcher default is
 * second, the built-in value is last.
 *
 * The mistake this guards is the one that makes a setting look broken: a launcher
 * default that is ignored because the instance always carries a value, or an
 * "unset" that behaves like a choice because a blank string was treated as one.
 */
class LauncherDefaultsTest {

    private val none = LauncherDefaults()
    private val launcher = LauncherDefaults(ramMb = 2048, renderer = "mobileglues", resolutionRatio = 75)

    @Test
    fun `the instance's own value wins`() {
        assertEquals("ltw", LauncherDefaults.rendererFor("ltw", launcher))
        assertEquals(100, LauncherDefaults.ratioFor(100, launcher))
        assertEquals(4096, LauncherDefaults.ramFor(4096, launcher, deviceRamMb = 3072))
    }

    @Test
    fun `the launcher default is used when the instance has none`() {
        assertEquals("mobileglues", LauncherDefaults.rendererFor(null, launcher))
        assertEquals("mobileglues", LauncherDefaults.rendererFor("   ", launcher))
        assertEquals(75, LauncherDefaults.ratioFor(null, launcher))
        assertEquals("a stored 0 means follow the launcher", 75, LauncherDefaults.ratioFor(0, launcher))
        assertEquals(2048, LauncherDefaults.ramFor(null, launcher, deviceRamMb = 3072))
        assertEquals(2048, LauncherDefaults.ramFor(0, launcher, deviceRamMb = 3072))
    }

    @Test
    fun `the built-in value is last`() {
        assertEquals("ltw", LauncherDefaults.rendererFor(null, none))
        assertEquals(100, LauncherDefaults.ratioFor(null, none))
        assertNull("with no default the core decides the RAM", LauncherDefaults.ramFor(null, none, null))
        assertEquals(3072, LauncherDefaults.ramFor(null, none, deviceRamMb = 3072))
    }

    @Test
    fun `a launcher default that was cleared stops applying`() {
        val cleared = LauncherDefaults(ramMb = null, renderer = null, resolutionRatio = null)
        assertEquals("ltw", LauncherDefaults.rendererFor(null, cleared))
        assertEquals(100, LauncherDefaults.ratioFor(null, cleared))
    }
}
