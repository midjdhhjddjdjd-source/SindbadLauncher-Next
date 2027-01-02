package com.sindbad.launcher.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Getting a profile out of a stranger's jar.
 *
 * NeoForge publishes no profile JSON, so its profile is `version.json` inside the
 * installer jar. An installer jar is a file somebody else wrote, which is why the
 * tests here are about what the reader refuses as much as what it returns: one
 * entry and no other, and a cap that holds even when the zip header lies about the
 * size.
 */
class LoaderProfileTest {

    private fun zip(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, bytes) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `the profile is the version json and nothing else`() {
        val jar = zip(
            mapOf(
                "install_profile.json" to """{"not":"the profile"}""".toByteArray(),
                "version.json" to """{"id":"neoforge-26.4.1.3-beta","inheritsFrom":"26.4.1"}""".toByteArray(),
                "data/unix_args.txt" to "-Dfoo=bar".toByteArray(),
            ),
        )
        val profile = LoaderProfile.readEntry(ByteArrayInputStream(jar), LoaderProfile.PROFILE_ENTRY)
        assertEquals(
            """{"id":"neoforge-26.4.1.3-beta","inheritsFrom":"26.4.1"}""",
            (profile as LoaderProfile.Ready).json,
        )
    }

    @Test
    fun `an entry over the cap is refused, not read`() {
        // A small cap stands in for the two megabytes, so the test is instant and
        // the behaviour is the same one.
        val jar = zip(mapOf("version.json" to ByteArray(100) { 'x'.code.toByte() }))
        val profile = LoaderProfile.readEntry(ByteArrayInputStream(jar), LoaderProfile.PROFILE_ENTRY, maxBytes = 10)
        assertTrue(profile is LoaderProfile.Invalid)
        assertTrue(
            "the message says the size, so a report can show why",
            (profile as LoaderProfile.Invalid).detail.contains("cap"),
        )
    }

    @Test
    fun `a jar without the entry is invalid, not empty`() {
        val jar = zip(mapOf("something-else.json" to "{}".toByteArray()))
        assertTrue(
            LoaderProfile.readEntry(ByteArrayInputStream(jar), LoaderProfile.PROFILE_ENTRY) is LoaderProfile.Invalid,
        )
    }

    @Test
    fun `something that is not a zip is invalid rather than an exception`() {
        val notAJar = "<html>404</html>".toByteArray()
        assertTrue(
            LoaderProfile.readEntry(ByteArrayInputStream(notAJar), LoaderProfile.PROFILE_ENTRY) is LoaderProfile.Invalid,
        )
    }

    @Test
    fun `fabric's profile comes from its own address`() {
        var asked: String? = null
        val profile = LoaderProfile.fetch(
            loader = ModLoader.Fabric,
            gameVersion = "26.4.1",
            loaderVersion = "0.20.1",
            fetchText = { url ->
                asked = url
                """{"id":"fabric-loader-0.20.1-26.4.1"}"""
            },
            fetchBytes = { error("fabric must not be asked for a jar") },
        )
        assertEquals(
            "https://meta.fabricmc.net/v2/versions/loader/26.4.1/0.20.1/profile/json",
            asked,
        )
        assertEquals("""{"id":"fabric-loader-0.20.1-26.4.1"}""", (profile as LoaderProfile.Ready).json)
    }

    @Test
    fun `neoforge's profile comes out of its installer jar`() {
        val jar = zip(mapOf("version.json" to """{"id":"neoforge-26.4.1.3-beta"}""".toByteArray()))
        var asked: String? = null
        val profile = LoaderProfile.fetch(
            loader = ModLoader.NeoForge,
            gameVersion = "26.4.1",
            loaderVersion = "26.4.1.3-beta",
            fetchText = { error("neoforge must not be asked for json") },
            fetchBytes = { url ->
                asked = url
                jar
            },
        )
        assertEquals(
            "https://maven.neoforged.net/releases/net/neoforged/neoforge/26.4.1.3-beta/" +
                "neoforge-26.4.1.3-beta-installer.jar",
            asked,
        )
        assertEquals("""{"id":"neoforge-26.4.1.3-beta"}""", (profile as LoaderProfile.Ready).json)
    }

    @Test
    fun `a blank profile is invalid and a broken connection is unreachable`() {
        val blank = LoaderProfile.fetch(
            loader = ModLoader.Quilt,
            gameVersion = "26.4.1",
            loaderVersion = "0.20.0-beta.9",
            fetchText = { "   " },
            fetchBytes = { error("not used") },
        )
        assertTrue(blank is LoaderProfile.Invalid)

        val down = LoaderProfile.fetch(
            loader = ModLoader.Quilt,
            gameVersion = "26.4.1",
            loaderVersion = "0.20.0-beta.9",
            fetchText = { throw java.io.IOException("Unable to resolve host") },
            fetchBytes = { error("not used") },
        )
        assertTrue(down is LoaderProfile.Unreachable)
    }

    @Test
    fun `where the profile comes from is a property of the loader`() {
        assertEquals(ProfileSource.Remote, ModLoader.Fabric.profileSource)
        assertEquals(ProfileSource.Remote, ModLoader.Quilt.profileSource)
        assertEquals(ProfileSource.InstallerJar, ModLoader.NeoForge.profileSource)
    }
}
