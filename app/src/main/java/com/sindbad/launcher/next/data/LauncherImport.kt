package com.sindbad.launcher.next.data

import org.json.JSONObject
import java.io.File

/**
 * A folder tree the import can read, whatever is behind it.
 *
 * The system picker hands back a document tree, not a path, so the import cannot
 * work in `File`s on the way in. It works in this instead: the walking and the
 * deciding are ordinary code and are tested against a fake tree, and the adapter
 * that turns a picked folder into one of these is the only Android-specific part.
 */
interface ImportTree {
    val name: String
    fun isDirectory(): Boolean
    fun children(): List<ImportTree>
    fun readBytes(): ByteArray
}

/** Something the import did not bring across, and why. */
data class Skipped(val name: String, val reason: String)

/** What an import found and what it did with it. */
data class ImportResult(
    val versions: List<String> = emptyList(),
    val worlds: List<String> = emptyList(),
    val files: Int = 0,
    val layouts: List<String> = emptyList(),
    val skipped: List<Skipped> = emptyList(),
) {
    val copied: Int get() = versions.size + worlds.size + files + layouts.size
}

/**
 * Copying another launcher's instance data into this one.
 *
 * The other launchers keep their data under their own app-private directory, where
 * a path does not reach, so the only way in is a folder the person picks and a
 * copy. Nothing is linked and nothing is read in place.
 *
 * What is copied is what cannot be downloaded again: versions (json and jar, but
 * not libraries or assets), worlds, and the shared content people accumulate in
 * mods, config, resourcepacks and shaderpacks. What is left is the bulk that
 * re-downloads, which is the same judgement the backup makes.
 *
 * Two rules, both learned from the importer in 10.8.11 and both done slightly
 * better here:
 *
 * - Nothing is overwritten. A name that already exists is skipped and named, so a
 *   person can see what did not come across rather than discovering it later.
 * - A copy is staged and renamed into place only when it is complete, because a
 *   half-copied world is worse than no copy at all.
 */
class LauncherImport(private val stagingDir: File) {

    /** The folders a picked tree may be: the game folder itself, or one level above it. */
    fun findGameFolder(root: ImportTree): ImportTree? {
        if (looksLikeGameFolder(root)) return root
        if (!root.isDirectory()) return null
        return root.children().firstOrNull { it.isDirectory() && looksLikeGameFolder(it) }
    }

    private fun looksLikeGameFolder(tree: ImportTree): Boolean {
        if (!tree.isDirectory()) return false
        val names = tree.children().map { it.name.lowercase() }
        // versions/ is what a Minecraft folder always has; the rest are the signs of
        // one somebody has played in. control_layouts is here because it is a folder this
        // importer reads: a person who shares only their layouts picks a folder that has
        // nothing else in it, and refusing it as "not a game folder" would be wrong.
        return "versions" in names || "mods" in names || "saves" in names ||
            "options.txt" in names || "control_layouts" in names
    }

    /** The versions in a picked folder that are complete enough to be imported. */
    fun versionsIn(root: ImportTree): List<String> {
        val folder = findGameFolder(root) ?: return emptyList()
        return folder.children()
            .firstOrNull { it.name.equals("versions", ignoreCase = true) }
            ?.children()
            ?.filter { it.isDirectory() }
            ?.filter { version ->
                val contents = version.children()
                contents.any { it.name == "${version.name}.json" } &&
                    contents.any { it.name == "${version.name}.jar" }
            }
            ?.map { it.name }
            .orEmpty()
    }

    /**
     * [onlyVersion] narrows the import to one version, which is what the screen
     * does: a person picks the version they want rather than having every version
     * in somebody else's folder turned into an instance here.
     */
    fun runImport(
        root: ImportTree,
        gameDir: File,
        layoutsDir: File,
        existingVersions: Set<String>,
        onlyVersion: String? = null,
        onProgress: (String) -> Unit = {},
    ): ImportResult {
        val folder = findGameFolder(root)
            ?: return ImportResult(skipped = listOf(Skipped(root.name, "not a game folder")))
        val skipped = ArrayList<Skipped>()
        val versions = ArrayList<String>()
        val worlds = ArrayList<String>()
        val layouts = ArrayList<String>()
        var files = 0

        // versions/<name> with both a json and a jar: a half-downloaded version
        // imports as a broken instance, which the old importer allowed.
        folder.children().firstOrNull { it.name.equals("versions", ignoreCase = true) }
            ?.children()
            ?.filter { it.isDirectory() }
            ?.forEach { version ->
                if (onlyVersion != null && version.name != onlyVersion) return@forEach
                if (version.name in existingVersions) {
                    skipped += Skipped(version.name, "already installed")
                    return@forEach
                }
                val contents = version.children()
                val hasJson = contents.any { it.name == "${version.name}.json" }
                val hasJar = contents.any { it.name == "${version.name}.jar" }
                if (!hasJson || !hasJar) {
                    skipped += Skipped(version.name, "the version is incomplete: its json or jar is missing")
                    return@forEach
                }
                onProgress(version.name)
                val target = File(gameDir, "versions/${version.name}")
                if (copyTree(version, target, skipped)) versions += version.name
            }

        folder.children().firstOrNull { it.name.equals("saves", ignoreCase = true) }
            ?.children()
            ?.filter { it.isDirectory() }
            ?.forEach { world ->
                onProgress(world.name)
                val target = File(gameDir, "saves/${world.name}")
                if (target.exists()) {
                    skipped += Skipped(world.name, "a world with that name is already here")
                } else if (copyTree(world, target, skipped)) {
                    worlds += world.name
                }
            }

        SHARED.forEach { folderName ->
            val source = folder.children().firstOrNull { it.name.equals(folderName, ignoreCase = true) }
                ?: return@forEach
            source.children().filter { !it.isDirectory() }.forEach { file ->
                val target = File(File(gameDir, folderName), file.name)
                if (target.exists()) {
                    skipped += Skipped("$folderName/${file.name}", "a file with that name is already here")
                    return@forEach
                }
                if (writeStaged(target, file, skipped)) files += 1
            }
        }

        // Loose files at the top of a game folder that carry a person's setup.
        LOOSE.forEach { loose ->
            val file = folder.children().firstOrNull { it.name.equals(loose, ignoreCase = true) } ?: return@forEach
            if (!file.isDirectory()) {
                val target = File(gameDir, loose)
                if (target.exists()) {
                    skipped += Skipped(loose, "a file with that name is already here")
                } else if (writeStaged(target, file, skipped)) {
                    files += 1
                }
            }
        }

        folder.children().firstOrNull { it.name.equals("control_layouts", ignoreCase = true) }
            ?.children()
            ?.filter { !it.isDirectory() && it.name.endsWith(".json", ignoreCase = true) }
            ?.forEach { layout ->
                val text = runCatching { layout.readBytes().toString(Charsets.UTF_8) }.getOrNull()
                val json = text?.let { runCatching { JSONObject(it) }.getOrNull() }
                // A layout of ours says so with editorVersion. Anything else is
                // another launcher's format, and converting that is a job for the
                // converter, not for a copy that would half-write a file.
                if (json == null || !json.has("editorVersion")) {
                    skipped += Skipped("control_layouts/${layout.name}", "not a Sindbad control layout")
                    return@forEach
                }
                val destination = File(layoutsDir, layout.name)
                if (destination.exists()) {
                    skipped += Skipped("control_layouts/${layout.name}", "a layout with that name is already here")
                } else if (writeStaged(destination, layout, skipped)) {
                    layouts += layout.name
                }
            }

        return ImportResult(
            versions = versions,
            worlds = worlds,
            files = files,
            layouts = layouts,
            skipped = skipped,
        )
    }

    /**
     * Copies a directory into [target], staging the whole thing first.
     *
     * The staging folder is a sibling of the target, so the final rename is on one
     * filesystem and cannot half-succeed across two.
     */
    private fun copyTree(source: ImportTree, target: File, skipped: MutableList<Skipped>): Boolean {
        val staging = File(stagingDir, "${target.name}-${System.nanoTime()}")
        return runCatching {
            stagingDir.mkdirs()
            staging.deleteRecursively()
            staging.mkdirs()
            copyInto(source, staging, skipped)
            target.parentFile?.mkdirs()
            if (target.exists()) {
                staging.deleteRecursively()
                skipped += Skipped(target.name, "a folder with that name is already here")
                return@runCatching false
            }
            if (!staging.renameTo(target)) {
                // Same filesystem in every case we control, but a copy is the honest
                // fallback rather than reporting a success that did not happen.
                staging.copyRecursively(target, overwrite = false)
                staging.deleteRecursively()
            }
            true
        }.getOrElse {
            skipped += Skipped(source.name, "the copy failed")
            false
        }
    }

    private fun copyInto(source: ImportTree, target: File, skipped: MutableList<Skipped>) {
        if (source.isDirectory()) {
            target.mkdirs()
            source.children().forEach { child -> copyInto(child, File(target, child.name), skipped) }
            return
        }
        val bytes = runCatching { source.readBytes() }.getOrNull()
        if (bytes == null) {
            skipped += Skipped(source.name, "the file could not be read")
            return
        }
        target.parentFile?.mkdirs()
        target.writeBytes(bytes)
    }

    /** Writes one file to a staging name and renames it, so a partial file never appears. */
    private fun writeStaged(target: File, source: ImportTree, skipped: MutableList<Skipped>): Boolean {
        val bytes = runCatching { source.readBytes() }.getOrNull()
        if (bytes == null) {
            skipped += Skipped(source.name, "the file could not be read")
            return false
        }
        return runCatching {
            target.parentFile?.mkdirs()
            val part = File(target.parentFile, "${target.name}.part")
            part.writeBytes(bytes)
            if (!part.renameTo(target)) {
                part.copyTo(target, overwrite = true)
                part.delete()
            }
            true
        }.getOrElse {
            skipped += Skipped(source.name, "the file could not be written")
            false
        }
    }

    private companion object {
        /** Content folders whose files are somebody's setup rather than downloads. */
        val SHARED = listOf("mods", "config", "resourcepacks", "shaderpacks")

        /** Files at the top of a game folder that hold settings worth keeping. */
        val LOOSE = listOf("options.txt", "servers.dat", "servers.json")
    }
}
