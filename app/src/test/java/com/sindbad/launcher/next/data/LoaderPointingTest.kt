package com.sindbad.launcher.next.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Moving an instance onto the loader version, without losing what it was.
 *
 * The config is the instance: its name, its RAM, its renderer, its player name and
 * its settings all live in this one object, and a repoint that rebuilt it from
 * scratch would quietly reset every one of them. So the test is mostly about what
 * survives.
 */
class LoaderPointingTest {

    private val merged = MergedProfile(
        id = "fabric-loader-0.20.1-26.4.1",
        versionDir = "fabric-loader-0.20.1-26.4.1",
        mainClass = "net.fabricmc.loader.impl.launch.knot.KnotClient",
        libraries = 122,
    )

    private fun config() = JSONObject(
        """
        {"id":"survival","name":"Survival","versionId":"26.4.1",
         "versionDirName":"26.4.1","createdAt":"2027-01-01T10:00:00Z",
         "playerName":"Moza","renderer":"ltw",
         "settings":{"ram_mb":2048,"resolution_ratio":80,"jvm_args":"-Dfoo=bar"}}
        """.trimIndent(),
    )

    @Test
    fun `the instance names the merged version and its folder`() {
        val pointed = LoaderPointing.apply(config(), merged)
        assertEquals("fabric-loader-0.20.1-26.4.1", pointed.getString("versionId"))
        assertEquals("fabric-loader-0.20.1-26.4.1", pointed.getString("versionDirName"))
    }

    @Test
    fun `everything else the instance had is still there`() {
        val pointed = LoaderPointing.apply(config(), merged)
        assertEquals("survival", pointed.getString("id"))
        assertEquals("Survival", pointed.getString("name"))
        assertEquals("Moza", pointed.getString("playerName"))
        assertEquals("ltw", pointed.getString("renderer"))
        assertEquals("2027-01-01T10:00:00Z", pointed.getString("createdAt"))
        val settings = pointed.getJSONObject("settings")
        assertEquals(2048, settings.getInt("ram_mb"))
        assertEquals(80, settings.getInt("resolution_ratio"))
        assertEquals("-Dfoo=bar", settings.getString("jvm_args"))
    }

    @Test
    fun `a config with no version folder is given one`() {
        // An older config predates versionDirName; the repoint has to write it, or
        // the instance names a version whose folder the planner cannot find.
        val old = JSONObject("""{"id":"survival","name":"Survival","versionId":"26.4.1"}""")
        val pointed = LoaderPointing.apply(old, merged)
        assertEquals("fabric-loader-0.20.1-26.4.1", pointed.getString("versionDirName"))
        assertTrue(pointed.has("versionId"))
    }
}
