package com.sindbad.launcher.next.ui.importer

import android.content.ContentResolver
import androidx.documentfile.provider.DocumentFile
import com.sindbad.launcher.next.data.ImportTree

/**
 * A folder the system picker handed back, read as an import tree.
 *
 * This is the only Android-specific part of the import: everything that decides
 * what to copy and what to skip works on [ImportTree] and is tested against a fake.
 * A tree that cannot be read answers with no children and no bytes rather than
 * throwing, because the import reports what it could not read instead of failing
 * the whole thing on one locked file.
 */
class DocumentTree(
    private val resolver: ContentResolver,
    private val file: DocumentFile,
) : ImportTree {

    override val name: String get() = file.name.orEmpty()

    override fun isDirectory(): Boolean = file.isDirectory

    override fun children(): List<ImportTree> =
        runCatching { file.listFiles().map { DocumentTree(resolver, it) } }.getOrDefault(emptyList())

    override fun readBytes(): ByteArray =
        runCatching {
            resolver.openInputStream(file.uri)?.use { it.readBytes() } ?: ByteArray(0)
        }.getOrDefault(ByteArray(0))
}
