package com.sindbad.launcher.next.data

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/**
 * A zip archive read as an import tree, so an export from another phone imports
 * through exactly the code that reads a picked folder.
 *
 * One tree for the whole archive, with virtual folders built from the entry names.
 * The zip is read on demand and closed with the tree, because an archive is a file
 * handle and holding a hundred of them open is how a phone runs out of them.
 */
class ZipTree(private val file: File) : ImportTree, java.io.Closeable {

    private val zip: ZipFile = ZipFile(file)

    override val name: String get() = file.nameWithoutExtension

    override fun isDirectory(): Boolean = true

    override fun children(): List<ImportTree> {
        val roots = zip.entries().toList()
            .filterNot { it.isDirectory }
            .map { it.name }
        return childrenOf("", roots)
    }

    override fun readBytes(): ByteArray = ByteArray(0)

    override fun close() {
        runCatching { zip.close() }
    }

    private fun childrenOf(prefix: String, names: List<String>): List<ImportTree> {
        val immediate = LinkedHashSet<String>()
        names.forEach { path ->
            if (!path.startsWith(prefix)) return@forEach
            val rest = path.removePrefix(prefix)
            if (rest.isEmpty()) return@forEach
            val head = rest.substringBefore('/')
            immediate += head
        }
        return immediate.map { head ->
            val path = prefix + head
            val isFolder = names.any { it.startsWith("$path/") }
            if (isFolder) {
                Folder(path, names)
            } else {
                FileEntryNode(path, zip.getEntry(path))
            }
        }
    }

    private inner class Folder(
        private val path: String,
        private val names: List<String>,
    ) : ImportTree {
        override val name: String get() = path.substringAfterLast('/')
        override fun isDirectory(): Boolean = true
        override fun children(): List<ImportTree> = childrenOf("$path/", names)
        override fun readBytes(): ByteArray = ByteArray(0)
    }

    private inner class FileEntryNode(
        private val path: String,
        private val entry: ZipEntry,
    ) : ImportTree {
        override val name: String get() = path.substringAfterLast('/')
        override fun isDirectory(): Boolean = false
        override fun children(): List<ImportTree> = emptyList()
        override fun readBytes(): ByteArray =
            runCatching { zip.getInputStream(entry).use { it.readBytes() } }.getOrDefault(ByteArray(0))
    }
}
