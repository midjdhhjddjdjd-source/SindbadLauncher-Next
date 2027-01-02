package com.sindbad.launcher.next.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Export and import are one feature seen from two ends, so the test is a round
 * trip: an instance goes out as a file and comes back through the import, and what
 * the export claims to carry has to arrive.
 *
 * This is the test that would have caught the failure mode worth fearing: an export
 * that produces an archive our own import refuses. Two halves that disagree turn a
 * transfer into a trap.
 */
class ExportRoundTripTest {

    private lateinit var root: File
    private lateinit var instanceDir: File
    private lateinit var gameDir: File
    private lateinit var layoutsDir: File
    private lateinit var stagingDir: File

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "export-${System.nanoTime()}")
        instanceDir = File(root, "survival").apply { mkdirs() }
        gameDir = File(instanceDir, "minecraft")
        layoutsDir = File(root, "controls").apply { mkdirs() }
        stagingDir = File(root, "staging")

        File(instanceDir, "instance.json").writeText(
            """{"id":"survival","name":"Survival","versionId":"26.4.1",
                "settings":{"ram_mb":2048,"controlLayout":"${layoutsDir.path}/thumbpad.json"}}""",
        )
        File(gameDir, "versions/26.4.1").mkdirs()
        File(gameDir, "versions/26.4.1/26.4.1.json").writeText("""{"id":"26.4.1"}""")
        File(gameDir, "versions/26.4.1/26.4.1.jar").writeText("client")
        File(gameDir, "saves/World").mkdirs()
        File(gameDir, "saves/World/level.dat").writeText("level")
        File(gameDir, "mods").mkdirs()
        File(gameDir, "mods/sodium.jar").writeText("mod")
        File(gameDir, "options.txt").writeText("fov:0.0")
        // Downloaded again, so deliberately not in the export.
        File(gameDir, "libraries/foo").mkdirs()
        File(gameDir, "libraries/foo/bar.jar").writeText("lib")
        File(layoutsDir, "thumbpad.json").writeText("""{"editorVersion":12,"layers":[]}""")
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    private fun export(): ByteArray {
        val out = ByteArrayOutputStream()
        val result = InstanceExport.write(instanceDir, gameDir, "26.4.1", layoutsDir, stagingDir, out)
        assertTrue("export succeeded: $result", result is ExportResult.Done)
        return out.toByteArray()
    }

    @Test
    fun `an exported instance imports back with everything it claimed`() {
        val bytes = export()
        val archive = File(root, "export.zip").apply { writeBytes(bytes) }
        val target = File(root, "new-phone/minecraft").apply { mkdirs() }
        val newLayouts = File(root, "new-phone/controls").apply { mkdirs() }

        ZipTree(archive).use { tree ->
            val found = LauncherImport(stagingDir).versionsIn(tree)
            assertEquals(listOf("26.4.1"), found)

            val result = LauncherImport(stagingDir).runImport(
                root = tree,
                gameDir = target,
                layoutsDir = newLayouts,
                existingVersions = emptySet(),
                onlyVersion = "26.4.1",
            )
            assertEquals(listOf("26.4.1"), result.versions)
            assertEquals(listOf("World"), result.worlds)
            assertTrue("a layout travels with the instance", File(newLayouts, "thumbpad.json").isFile)
        }

        assertEquals("""{"id":"26.4.1"}""", File(target, "versions/26.4.1/26.4.1.json").readText())
        assertEquals("client", File(target, "versions/26.4.1/26.4.1.jar").readText())
        assertEquals("level", File(target, "saves/World/level.dat").readText())
        assertEquals("mod", File(target, "mods/sodium.jar").readText())
        assertEquals("fov:0.0", File(target, "options.txt").readText())
        assertTrue("libraries are not carried", !File(target, "libraries").exists())
    }

    @Test
    fun `an instance whose version folder is missing is not exported`() {
        File(gameDir, "versions/26.4.1").deleteRecursively()
        val out = ByteArrayOutputStream()
        val result = InstanceExport.write(instanceDir, gameDir, "26.4.1", layoutsDir, stagingDir, out)
        assertTrue(result is ExportResult.Failed)
        assertEquals(0, out.size())
    }

    @Test
    fun `the staging file is cleaned up either way`() {
        export()
        assertTrue(stagingDir.listFiles().orEmpty().isEmpty())
        File(gameDir, "versions/26.4.1").deleteRecursively()
        InstanceExport.write(instanceDir, gameDir, "26.4.1", layoutsDir, stagingDir, ByteArrayOutputStream())
        assertTrue(stagingDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `an export is a zip with the version json and jar in it`() {
        val bytes = export()
        val archive = File(root, "check.zip").apply { writeBytes(bytes) }
        ZipTree(archive).use { tree ->
            val names = tree.children().first { it.name == "versions" }.children()
                .first { it.name == "26.4.1" }.children().map { it.name }
            assertNotNull(names.firstOrNull { it == "26.4.1.json" })
            assertNotNull(names.firstOrNull { it == "26.4.1.jar" })
        }
    }
}
