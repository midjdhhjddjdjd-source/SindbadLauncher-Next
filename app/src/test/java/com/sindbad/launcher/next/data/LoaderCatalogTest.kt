package com.sindbad.launcher.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Reading the three loaders' build lists.
 *
 * The fixtures are real answers, captured from the live services on 2 January
 * 2027 and trimmed to the fields the picker reads: the profile payload
 * (`launcherMeta`) is the install side's business, not the picker's. What is
 * worth testing is that the three services disagree and the parser does not
 * pretend otherwise: Fabric answers HTTP 400 with an empty array for a game
 * version it has no build for, Quilt answers HTTP 404 with a JSON error, and
 * NeoForge publishes every build it ever made in one list, numbered by game
 * version.
 */
class LoaderCatalogTest {

    private fun fixture(name: String): String =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("loaders/$name")) {
            "missing fixture loaders/$name"
        }.bufferedReader().use { it.readText() }

    @Test
    fun `fabric builds are read with their stable flag`() {
        val list = LoaderCatalog.parse(ModLoader.Fabric, "1.21.11", 200, fixture("fabric_1_21_11.json"))
        val builds = (list as LoaderList.Ready).builds
        assertEquals(listOf("0.20.1", "0.20.0", "0.19.5"), builds.map { it.version })
        // The real answer for 1.21.11: only the newest is flagged stable. That is
        // the field being read rather than defaulted to true.
        assertEquals(listOf(true, false, false), builds.map { it.stable })
    }

    @Test
    fun `an empty fabric answer is no build, not a failure`() {
        // This is the real shape: HTTP 400 and an empty array.
        val list = LoaderCatalog.parse(ModLoader.Fabric, "1.99.99", 400, "[]")
        assertEquals(LoaderList.NoBuildForThisVersion, list)
    }

    @Test
    fun `quilt pre-releases are not called stable`() {
        val list = LoaderCatalog.parse(ModLoader.Quilt, "1.21.11", 200, fixture("quilt_1_21_11.json"))
        val builds = (list as LoaderList.Ready).builds
        assertEquals("beta.9 is the newest of the three", "0.20.0-beta.9", builds.first().version)
        assertTrue("quilt carries no stable flag, so the version string decides", builds.none { it.stable })
    }

    @Test
    fun `quilt's 404 for an unknown game version is no build`() {
        val list = LoaderCatalog.parse(ModLoader.Quilt, "1.0-not-a-version", 404, fixture("quilt_not_found.json"))
        assertEquals(LoaderList.NoBuildForThisVersion, list)
    }

    @Test
    fun `a broken answer is unreachable rather than empty`() {
        assertTrue(LoaderCatalog.parse(ModLoader.Quilt, "1.21.11", 500, "boom") is LoaderList.Unreachable)
        assertTrue(LoaderCatalog.parse(ModLoader.Fabric, "1.21.11", 502, "<html>") is LoaderList.Unreachable)
        assertTrue(LoaderCatalog.parse(ModLoader.NeoForge, "1.21.11", 500, "{}") is LoaderList.Unreachable)
    }

    @Test
    fun `neoforge builds are chosen by the game version they are numbered for`() {
        val body = fixture("neoforge_versions.json")

        val modern = (LoaderCatalog.parse(ModLoader.NeoForge, "26.4.1", 200, body) as LoaderList.Ready).builds
        assertEquals(listOf("26.4.1.3-beta", "26.4.1.2-beta", "26.4.1.1-beta", "26.4.1.0-beta"), modern.map { it.version })
        assertTrue("a -beta suffix is not stable", modern.none { it.stable })

        val older = (LoaderCatalog.parse(ModLoader.NeoForge, "1.21.11", 200, body) as LoaderList.Ready).builds
        assertEquals(listOf("21.11.2-beta", "21.11.1-beta", "21.11.0-beta"), older.map { it.version })
    }

    @Test
    fun `neoforge's prefix does not run into a longer number`() {
        // 21.1. must not match 21.10.5, which is what a prefix without its dot
        // would do, and that would offer somebody the wrong game version's build.
        assertEquals("21.1.", LoaderCatalog.prefixFor("1.21.1"))
        assertEquals("26.4.1.", LoaderCatalog.prefixFor("26.4.1"))
        assertEquals("20.2.", LoaderCatalog.prefixFor("1.20.2"))
    }

    @Test
    fun `a game version with no neoforge build is no build`() {
        val list = LoaderCatalog.parse(ModLoader.NeoForge, "1.99.99", 200, fixture("neoforge_versions.json"))
        assertEquals(LoaderList.NoBuildForThisVersion, list)
    }

    @Test
    fun `versions sort numerically, not as text`() {
        assertTrue("beta.10 comes after beta.9", LoaderCatalog.compareVersions("0.20.0-beta.10", "0.20.0-beta.9") > 0)
        assertTrue(LoaderCatalog.compareVersions("26.4.1.13-beta", "26.4.1.9-beta") > 0)
        assertTrue("a release beats a pre-release of the same numbers", LoaderCatalog.compareVersions("0.20.1", "0.20.1-beta.1") > 0)
        assertTrue(LoaderCatalog.compareVersions("0.19.5", "0.20.0") < 0)
        assertFalse(LoaderCatalog.compareVersions("0.20.1", "0.20.1") != 0)
    }

    @Test
    fun `each loader is asked at its own address`() {
        assertEquals("https://meta.fabricmc.net/v2/versions/loader/1.21.11", LoaderCatalog.url(ModLoader.Fabric, "1.21.11"))
        assertEquals("https://meta.quiltmc.org/v3/versions/loader/1.21.11", LoaderCatalog.url(ModLoader.Quilt, "1.21.11"))
        assertEquals(LoaderCatalog.NEOFORGE_VERSIONS, LoaderCatalog.url(ModLoader.NeoForge, "1.21.11"))
    }
}
