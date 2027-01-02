package com.sindbad.launcher.next.data

import java.io.File
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What an export came back with. */
sealed interface ExportResult {
    data class Done(val files: Int, val bytes: Long) : ExportResult
    data class Failed(val detail: String) : ExportResult
}

/**
 * Exporting an instance as a file another phone's import accepts.
 *
 * The archive is laid out as a game folder, because that is what the import reads:
 * `versions/<id>/` with the json and the jar, `saves/`, `mods/`, the other content
 * folders, the loose settings files, and `control_layouts/`. Nothing new is
 * invented, and that is the whole point: a person exports on one phone and imports
 * on another, so the two halves have to agree by construction rather than by two
 * pieces of code that were written to match.
 *
 * What is not exported is what the import does not take and cannot use: libraries
 * and assets, which download again, and the account, which never leaves the phone.
 *
 * The archive is written to a staging file first and read back before it is handed
 * over, so an export that is truncated or missing its version json fails here
 * rather than on the other phone.
 */
object InstanceExport {

    /** The content folders carried over, matching what the import reads. */
    val FOLDERS = listOf("saves", "mods", "config", "resourcepacks", "shaderpacks")

    /** Loose files at the top of a game folder that hold somebody's setup. */
    val LOOSE = listOf("options.txt", "servers.dat", "servers.json")

    fun write(
        instanceDir: File,
        gameDir: File,
        versionId: String,
        layoutsDir: File,
        stagingDir: File,
        out: OutputStream,
    ): ExportResult {
        val staging = File(stagingDir, "export-${System.nanoTime()}.zip")
        return runCatching {
            stagingDir.mkdirs()
            staging.delete()
            var files = 0
            var bytes = 0L

            ZipOutputStream(staging.outputStream().buffered()).use { zip ->
                fun add(base: File, rootFor: File, prefix: String) {
                    val walked = if (base.isDirectory) {
                        base.walkTopDown().filter { it.isFile }.toList()
                    } else {
                        listOf(base)
                    }
                    walked.forEach { file ->
                        val relative = file.relativeTo(rootFor).invariantSeparatorsPath
                        zip.putNextEntry(ZipEntry(prefix + relative))
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        files += 1
                        bytes += file.length()
                    }
                }

                val versionDir = File(File(gameDir, "versions"), versionId)
                if (!versionDir.isDirectory) {
                    // return@runCatching, not return: a plain return leaves this function
                    // before the cleanup below, and the staging file stays on disk.
                    return@runCatching ExportResult.Failed("versions/$versionId is not there to export")
                }
                add(versionDir, gameDir, "")

                FOLDERS.forEach { name ->
                    val dir = File(gameDir, name)
                    if (dir.exists()) add(dir, gameDir, "")
                }
                LOOSE.forEach { name ->
                    val file = File(gameDir, name)
                    if (file.isFile) add(file, gameDir, "")
                }
                // Layouts the instance uses, by the file the config names.
                val chosen = runCatching {
                    File(instanceDir, "instance.json").readText()
                        .let { org.json.JSONObject(it).optJSONObject("settings")?.optString("controlLayout") }
                }.getOrNull()
                val layoutName = chosen?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                if (layoutName != null) {
                    val layout = File(layoutsDir, layoutName)
                    if (layout.isFile) {
                        zip.putNextEntry(ZipEntry("control_layouts/$layoutName"))
                        layout.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                        files += 1
                        bytes += layout.length()
                    }
                }
            }

            // Read it back before handing it over: an export the import would refuse
            // is worse than no export at all.
            val verified = verify(staging, versionId)
            if (verified != null) return@runCatching ExportResult.Failed(verified)

            staging.inputStream().use { it.copyTo(out) }
            ExportResult.Done(files, bytes)
        }.getOrElse { ExportResult.Failed(it.message ?: it.toString()) }
            .also { staging.delete() }
    }

    /** Null when the archive carries what it claims, or the reason it does not. */
    private fun verify(archive: File, versionId: String): String? {
        val names = ArrayList<String>()
        runCatching {
            ZipInputStream(archive.inputStream().buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    names += entry.name
                    entry = zip.nextEntry
                }
            }
        }.getOrElse { return "the archive could not be read back: ${it.message}" }
        if ("versions/$versionId/$versionId.json" !in names) return "the version json is missing"
        if ("versions/$versionId/$versionId.jar" !in names) return "the version jar is missing"
        return null
    }
}
