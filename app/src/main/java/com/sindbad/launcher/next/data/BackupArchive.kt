package com.sindbad.launcher.next.data

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** What a backup or a restore came back with. */
sealed interface BackupResult {
    data class Done(val files: Int, val bytes: Long) : BackupResult

    /** The archive is not one of ours, or is one of ours and is damaged. */
    data class Invalid(val detail: String) : BackupResult

    /** The archive could not be written or read at all. */
    data class Failed(val detail: String) : BackupResult
}

/**
 * The zip an instance's backup is: a manifest, and the files a person would lose.
 *
 * What goes in is deliberate and excludes everything that can be downloaded again:
 * no `versions/`, no `libraries/`, no `assets/`. Those are hundreds of megabytes
 * that the launcher can fetch again on any device, and a backup that carries them
 * is a backup nobody makes twice. What is left is the part that exists only here:
 * the instance's config, its worlds, its mods, its options and its server list.
 *
 * Restoring never writes over an existing folder. Every entry is checked to be a
 * plain relative path that stays inside the target, so an archive that names
 * `../something` is refused rather than obeyed: a backup file is a stranger's file
 * the moment it comes from somewhere else, and a restore is the one operation in
 * this app that writes a whole tree at once.
 */
object BackupArchive {

    const val MANIFEST = "sindbad-backup.json"
    const val SCHEMA = 1

    /** Per-entry cap, so a zip that claims to expand to a terabyte is refused. */
    const val MAX_ENTRY_BYTES = 512L * 1024 * 1024

    /** The instance's own files: the config that says what it is. */
    val KEPT_AT_INSTANCE = listOf("instance.json")

    /**
     * The game folder's parts, written under `minecraft/` so the archive mirrors
     * the layout it came from and a restore needs no map of its own.
     */
    val KEPT_IN_GAME = listOf(
        "options.txt",
        "servers.dat",
        "servers.json",
        "saves",
        "mods",
        "config",
        "resourcepacks",
        "shaderpacks",
        "screenshots",
    )

    fun write(
        instanceDir: File,
        gameDir: File,
        instanceName: String,
        versionId: String,
        out: OutputStream,
    ): BackupResult {
        var files = 0
        var bytes = 0L
        return runCatching {
            ZipOutputStream(out.buffered()).use { zip ->
                val manifest = JSONObject()
                    .put("schema", SCHEMA)
                    .put("name", instanceName)
                    .put("versionId", versionId)
                    .put("createdAt", System.currentTimeMillis())
                zip.putNextEntry(ZipEntry(MANIFEST))
                zip.write(manifest.toString().toByteArray())
                zip.closeEntry()

                fun addTree(base: File, rootFor: File, prefix: String) {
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

                KEPT_AT_INSTANCE.forEach { name ->
                    val entry = File(instanceDir, name)
                    if (entry.exists()) addTree(entry, instanceDir, "")
                }
                KEPT_IN_GAME.forEach { name ->
                    val entry = File(gameDir, name)
                    if (entry.exists()) addTree(entry, gameDir, "minecraft/")
                }
            }
            BackupResult.Done(files, bytes)
        }.getOrElse { BackupResult.Failed(it.message ?: it.toString()) }
    }

    /** The manifest of an archive, or null when it is not one of ours. */
    fun manifest(input: InputStream): JSONObject? = runCatching {
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name == MANIFEST) {
                    val text = zip.readBytes().toString(Charsets.UTF_8)
                    return@use JSONObject(text)
                }
                entry = zip.nextEntry
            }
            null
        }
    }.getOrNull()

    /**
     * Writes an archive's files into [target], refusing anything that would land
     * outside it.
     *
     * [onFile] is called for each file written, so a screen can show progress on a
     * world that is larger than the person expected.
     */
    fun extract(input: InputStream, target: File, onFile: (String) -> Unit = {}): BackupResult {
        var files = 0
        var bytes = 0L
        return runCatching {
            ZipInputStream(input.buffered()).use archive@{ zip ->
                // The manifest is the first entry our writer writes, and an archive without
                // one is not a backup of ours. Checking it before the first file is written
                // is what makes a damaged or foreign zip a refusal instead of an empty
                // restore that reports success: a truncated stream ends with no entries at
                // all, and without this it reads as a backup of nothing.
                val first = zip.nextEntry
                if (first == null || first.name != MANIFEST) {
                    return@archive BackupResult.Invalid(
                        "not a Sindbad backup: the first entry is ${first?.name ?: "missing"}",
                    )
                }
                var entry = zip.nextEntry
                while (entry != null) {
                    if (entry.isDirectory || entry.name == MANIFEST) {
                        entry = zip.nextEntry
                        continue
                    }
                    val relative = plainRelativePath(entry.name)
                        ?: return@archive BackupResult.Invalid("the archive names a path outside the instance: ${entry.name}")
                    val destination = File(target, relative)
                    if (!destination.canonicalPath.startsWith(target.canonicalPath + File.separator)) {
                        return@archive BackupResult.Invalid("the archive names a path outside the instance: ${entry.name}")
                    }
                    destination.parentFile?.mkdirs()
                    var written = 0L
                    destination.outputStream().use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = zip.read(buffer)
                            if (read <= 0) break
                            written += read
                            if (written > MAX_ENTRY_BYTES) {
                                return@archive BackupResult.Invalid("${entry.name} is larger than a backup entry can be")
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                    files += 1
                    bytes += written
                    onFile(relative)
                    entry = zip.nextEntry
                }
                BackupResult.Done(files, bytes)
            }
        }.getOrElse { BackupResult.Failed(it.message ?: it.toString()) }
    }

    /**
     * A relative path that stays inside the folder it is joined to, or null.
     *
     * Absolute paths, drive letters, `..` segments and backslashes are all refused:
     * a zip entry is the one name in this app that comes from outside it.
     */
    fun plainRelativePath(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("/") || trimmed.startsWith("\\")) return null
        if (trimmed.contains('\\')) return null
        if (trimmed.length > 1 && trimmed[1] == ':') return null
        val parts = trimmed.split('/')
        if (parts.any { it.isEmpty() || it == "." || it == ".." }) return null
        return parts.joinToString("/")
    }

    /** The manifest's own fields, read defensively. */
    fun nameOf(manifest: JSONObject): String = manifest.optString("name").ifBlank { "Instance" }

    fun versionOf(manifest: JSONObject): String = manifest.optString("versionId")

    fun schemaOf(manifest: JSONObject): Int = manifest.optInt("schema", 0)

}
