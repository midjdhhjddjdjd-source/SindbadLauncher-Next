package com.sindbad.launcher.next.data

import java.io.File

/** One thing in an instance's game folder that a launcher has to let you touch. */
data class FileEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedAt: Long,
)

/**
 * The four folders a person actually opens: worlds, screenshots, resource packs
 * and shader packs.
 *
 * This is deliberately not a file browser. A browser would be a worse version of
 * the one Android already has, and the game folder button covers the rest. What a
 * launcher has to offer is the short list of things people manage from inside it.
 */
class InstanceFiles(private val store: InstanceStore) {

    fun worlds(instanceId: String): List<FileEntry> =
        list(File(store.gameDir(instanceId), "saves")) { it.isDirectory }

    fun screenshots(instanceId: String): List<FileEntry> =
        list(File(store.gameDir(instanceId), "screenshots")) {
            it.isFile && it.name.endsWith(".png", ignoreCase = true)
        }

    fun resourcePacks(instanceId: String): List<FileEntry> =
        list(File(store.gameDir(instanceId), "resourcepacks")) { true }

    fun shaderPacks(instanceId: String): List<FileEntry> =
        list(File(store.gameDir(instanceId), "shaderpacks")) { true }

    /** Deletes one entry. Only ever called for a path this class listed. */
    fun delete(entry: FileEntry): Boolean = runCatching {
        val file = File(entry.path)
        if (file.isDirectory) file.deleteRecursively() else file.delete()
    }.getOrDefault(false)

    private fun list(dir: File, keep: (File) -> Boolean): List<FileEntry> {
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles().orEmpty()
            .filter(keep)
            // Newest first: the world or screenshot someone wants is almost always
            // the one they just made.
            .sortedByDescending { it.lastModified() }
            .map { file ->
                FileEntry(
                    name = file.name,
                    path = file.absolutePath,
                    isDirectory = file.isDirectory,
                    sizeBytes = if (file.isDirectory) dirSize(file) else file.length(),
                    modifiedAt = file.lastModified(),
                )
            }
    }

    private fun dirSize(dir: File): Long =
        dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
}
