package com.sindbad.launcher.next.data

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * The call site, tested without a device and without a native library.
 *
 * The core call is a function parameter, so a test hands in a fake and looks at
 * exactly what the core was asked. What matters here: the base version's json is
 * read from the instance's own versions folder, a missing base version refuses
 * before the core is called at all, and the app does not derive the merged
 * version's id. The core names it; the app repeating that arithmetic is how the
 * two would disagree.
 */
class LoaderInstallerTest {

    private lateinit var root: File
    private lateinit var gameDir: File
    private lateinit var instanceRoot: File
    private var asked: String? = null
    private var reply: String = """{"ok":false,"kind":"parent_missing","error":"x"}"""

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "loader-installer-${System.nanoTime()}")
        instanceRoot = File(root, "survival")
        gameDir = File(instanceRoot, "minecraft")
        gameDir.mkdirs()
        asked = null
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun installer() = LoaderInstaller { request ->
        asked = request
        reply
    }

    private fun installBaseVersion(id: String) {
        val dir = File(gameDir, "versions/$id")
        dir.mkdirs()
        File(dir, "$id.json").writeText("""{"id":"$id","mainClass":"net.minecraft.client.main.Main"}""")
    }

    @Test
    fun `the base version's json comes from the instance's own versions folder`() {
        installBaseVersion("26.4.1")
        val found = installer().parentJson(gameDir, "26.4.1")
        assertEquals("""{"id":"26.4.1","mainClass":"net.minecraft.client.main.Main"}""", found)
    }

    @Test
    fun `a missing base version refuses before the core is asked`() {
        val reply = installer().plan(
            instanceRoot = instanceRoot,
            gameDir = gameDir,
            baseVersionId = "26.4.1",
            loader = ModLoader.Fabric,
            loaderVersion = "0.20.1",
            profileJson = """{"id":"fabric-loader-0.20.1-26.4.1"}""",
            assetIndexJson = "",
            arch = "aarch64",
        )
        assertEquals(LoaderFailure.ParentNotInstalled, (reply as LoaderInstallReply.Failed).kind)
        assertNull("the core was never asked", asked)
    }

    @Test
    fun `the core is asked for a merge, not for a version id`() {
        installBaseVersion("26.4.1")
        reply = """{"ok":false,"kind":"profile_invalid","error":"no main class"}"""
        installer().plan(
            instanceRoot = instanceRoot,
            gameDir = gameDir,
            baseVersionId = "26.4.1",
            loader = ModLoader.Fabric,
            loaderVersion = "0.20.1",
            profileJson = """{"id":"fabric-loader-0.20.1-26.4.1"}""",
            assetIndexJson = "",
            arch = "aarch64",
        )
        val request = JSONObject(asked!!)
        assertEquals("fabric", request.getString("loaderId"))
        assertEquals("0.20.1", request.getString("loaderVersion"))
        assertEquals("26.4.1", request.getString("baseVersionId"))
        assertEquals(instanceRoot.path, request.getString("instanceRoot"))
        assertEquals("aarch64", request.getString("arch"))
        assertEquals(
            """{"id":"26.4.1","mainClass":"net.minecraft.client.main.Main"}""",
            request.getString("parentVersionJson"),
        )
        // The id and the folder are the core's to name. A request that carried
        // them would be the app deciding what Rust then has to agree with.
        assertFalse(request.has("id"))
        assertFalse(request.has("versionDir"))
    }

    @Test
    fun `a ready answer comes back as the plan and the merged profile`() {
        installBaseVersion("26.4.1")
        reply = """
            {"ok":true,"plan":{"totalBytes":10,"tasks":[]},
             "merged":{"id":"fabric-loader-0.20.1-26.4.1","versionDir":"fabric-loader-0.20.1-26.4.1",
                       "mainClass":"net.fabricmc.loader.impl.launch.knot.KnotClient","libraries":8}}
        """.trimIndent()
        val ready = installer().plan(
            instanceRoot = instanceRoot,
            gameDir = gameDir,
            baseVersionId = "26.4.1",
            loader = ModLoader.Fabric,
            loaderVersion = "0.20.1",
            profileJson = "{}",
            assetIndexJson = "",
            arch = "aarch64",
        ) as LoaderInstallReply.Ready
        assertEquals(10L, ready.plan.totalBytes)
        assertEquals("fabric-loader-0.20.1-26.4.1", ready.merged.id)
        assertEquals(8, ready.merged.libraries)
    }

    @Test
    fun `only fabric and quilt have a profile address`() {
        assertTrue(
            LoaderCatalog.profileUrl(ModLoader.Fabric, "1.21.11", "0.20.1")!!
                .endsWith("/v2/versions/loader/1.21.11/0.20.1/profile/json"),
        )
        assertTrue(
            LoaderCatalog.profileUrl(ModLoader.Quilt, "1.21.11", "0.20.0-beta.9")!!
                .endsWith("/v3/versions/loader/1.21.11/0.20.0-beta.9/profile/json"),
        )
        // NeoForge publishes no profile JSON at its maven path: the profile is
        // version.json inside the installer jar, which is a decision, not a URL.
        assertNull(LoaderCatalog.profileUrl(ModLoader.NeoForge, "26.4.1", "26.4.1.3-beta"))
    }
}
