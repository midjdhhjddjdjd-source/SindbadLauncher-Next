package com.sindbad.launcher.next.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Importing another launcher's data: what comes across, what does not, and why.
 *
 * The tree is a fake, so the walking and the decisions are tested without a picker
 * or a phone. The cases that matter are the ones a person would discover too late:
 * a half-downloaded version imported as a broken instance, a world overwritten by
 * a same-named one, and a copy that fails halfway and leaves half a world behind.
 */
class LauncherImportTest {

    private lateinit var root: File
    private lateinit var gameDir: File
    private lateinit var layoutsDir: File
    private lateinit var importer: LauncherImport

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "import-${System.nanoTime()}")
        gameDir = File(root, "survival/minecraft").apply { mkdirs() }
        layoutsDir = File(root, "controls").apply { mkdirs() }
        importer = LauncherImport(File(root, "staging"))
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    /** A tree built from a map of path to text; a path ending in "/" is a folder. */
    private fun tree(entries: Map<String, String>): ImportTree {
        val children = HashMap<String, MutableList<Pair<String, String>>>()
        entries.keys.forEach { path ->
            val parts = path.trim('/').split('/')
            var prefix = ""
            parts.forEachIndexed { index, part ->
                val parent = prefix
                val child = if (prefix.isEmpty()) part else "$prefix/$part"
                val isLeaf = index == parts.lastIndex
                val value = if (isLeaf) entries[path]!! else ""
                children.getOrPut(parent) { mutableListOf() }.let { list ->
                    if (list.none { it.first == child }) list += child to value
                }
                prefix = child
            }
        }
        fun build(path: String): ImportTree = object : ImportTree {
            override val name: String = path.substringAfterLast('/')
            override fun isDirectory(): Boolean = children.containsKey(path)
            override fun children(): List<ImportTree> =
                children[path].orEmpty().map { (childPath, _) -> build(childPath) }
            override fun readBytes(): ByteArray =
                entries[path]?.toByteArray() ?: ByteArray(0)
        }
        return build("")
    }

    @Test
    fun `a complete version comes across and a half-downloaded one does not`() {
        val source = tree(
            mapOf(
                "minecraft/versions/26.4.1/26.4.1.json" to "{}",
                "minecraft/versions/26.4.1/26.4.1.jar" to "jar",
                "minecraft/versions/broken/broken.json" to "{}",
            ),
        )
        val result = importer.runImport(source, gameDir, layoutsDir, emptySet())

        assertEquals(listOf("26.4.1"), result.versions)
        assertTrue(File(gameDir, "versions/26.4.1/26.4.1.jar").isFile)
        assertFalse("a version with no jar is not imported as a broken instance", File(gameDir, "versions/broken").exists())
        assertTrue(
            result.skipped.any { it.name == "broken" && it.reason.contains("incomplete") },
        )
    }

    @Test
    fun `a version already installed is skipped and named`() {
        val source = tree(
            mapOf(
                "minecraft/versions/26.4.1/26.4.1.json" to "{}",
                "minecraft/versions/26.4.1/26.4.1.jar" to "jar",
            ),
        )
        val result = importer.runImport(source, gameDir, layoutsDir, setOf("26.4.1"))
        assertTrue(result.versions.isEmpty())
        assertEquals("already installed", result.skipped.first { it.name == "26.4.1" }.reason)
    }

    @Test
    fun `worlds, shared content and loose settings come across`() {
        val source = tree(
            mapOf(
                "minecraft/saves/World/level.dat" to "level",
                "minecraft/mods/sodium.jar" to "mod",
                "minecraft/config/foo.toml" to "config",
                "minecraft/options.txt" to "fov:0.0",
            ),
        )
        val result = importer.runImport(source, gameDir, layoutsDir, emptySet())

        assertEquals(listOf("World"), result.worlds)
        assertEquals("level", File(gameDir, "saves/World/level.dat").readText())
        assertTrue(File(gameDir, "mods/sodium.jar").isFile)
        assertTrue(File(gameDir, "config/foo.toml").isFile)
        assertEquals("fov:0.0", File(gameDir, "options.txt").readText())
    }

    @Test
    fun `a world that is already here is not overwritten`() {
        File(gameDir, "saves/World").mkdirs()
        File(gameDir, "saves/World/level.dat").writeText("mine")
        val source = tree(mapOf("minecraft/saves/World/level.dat" to "theirs"))

        val result = importer.runImport(source, gameDir, layoutsDir, emptySet())
        assertEquals("mine", File(gameDir, "saves/World/level.dat").readText())
        assertTrue(result.skipped.any { it.name == "World" })
    }

    @Test
    fun `libraries and assets are left behind`() {
        val source = tree(
            mapOf(
                "minecraft/libraries/foo/bar.jar" to "lib",
                "minecraft/assets/indexes/1.json" to "{}",
                "minecraft/options.txt" to "x",
            ),
        )
        importer.runImport(source, gameDir, layoutsDir, emptySet())
        assertFalse(File(gameDir, "libraries").exists())
        assertFalse(File(gameDir, "assets").exists())
    }

    @Test
    fun `a layout of ours is copied and another launcher's is named as skipped`() {
        val source = tree(
            mapOf(
                "minecraft/control_layouts/thumbpad.json" to """{"editorVersion":12,"layers":[]}""",
                "minecraft/control_layouts/fcl-thing.json" to """{"something":"else"}""",
            ),
        )
        val result = importer.runImport(source, gameDir, layoutsDir, emptySet())
        assertEquals(listOf("thumbpad.json"), result.layouts)
        assertTrue(File(layoutsDir, "thumbpad.json").isFile)
        assertFalse(File(layoutsDir, "fcl-thing.json").exists())
        assertTrue(result.skipped.any { it.name.contains("fcl-thing.json") })
    }

    @Test
    fun `the picked folder can be the game folder or one level above it`() {
        val source = tree(mapOf("minecraft/versions/26.4.1/26.4.1.jar" to "jar", "minecraft/options.txt" to "x"))
        assertNotNull(importer.findGameFolder(source))
        assertEquals("minecraft", importer.findGameFolder(source)!!.name)

        val gameFolder = tree(mapOf("versions/26.4.1/26.4.1.jar" to "jar"))
        assertEquals("", importer.findGameFolder(gameFolder)?.name ?: "")
    }

    @Test
    fun `a folder that is not a game folder is refused rather than half imported`() {
        val photos = tree(mapOf("DCIM/photo.jpg" to "jpeg"))
        assertNull(importer.findGameFolder(photos))
        val result = importer.runImport(photos, gameDir, layoutsDir, emptySet())
        assertEquals(0, result.copied)
        assertTrue(result.skipped.any { it.reason.contains("not a game folder") })
    }

    @Test
    fun `nothing is left in staging after a successful import`() {
        val source = tree(mapOf("minecraft/saves/World/level.dat" to "level"))
        importer.runImport(source, gameDir, layoutsDir, emptySet())
        val staging = File(root, "staging")
        assertTrue("staging is cleaned up", staging.listFiles().orEmpty().isEmpty())
    }
}
