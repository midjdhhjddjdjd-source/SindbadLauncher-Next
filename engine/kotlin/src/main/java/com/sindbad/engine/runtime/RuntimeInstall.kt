package com.sindbad.engine.runtime

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths
import java.security.MessageDigest
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream

/** One file of a runtime pack, as the pinned manifest describes it. */
data class RuntimePackFile(
    /** The file's name inside the pack directory, for example `universal.tar.xz`. */
    val name: String,
    val size: Long,
    val sha256: String,
)

/**
 * A runtime we can install: the four runtimes are `jre8`, `jre17`, `jre21` and
 * `jre25`, and the id is the folder name on disk.
 *
 * The files are `.tar.xz` packs, the universal one first and then the device's
 * ABI pack over it. [files] may be listed in any order; the installer unpacks the
 * universal pack first because the ABI pack overwrites parts of it.
 */
data class RuntimePack(
    val id: String,
    val javaMajor: Int,
    val arch: String,
    val version: String,
    val files: List<RuntimePackFile>,
    /**
     * True only for a distribution whose Java lives under a `jre/` child and
     * carries `bin/javac`. The packs we ship are JREs with `bin/java` at the
     * runtime root, so this is false for them, including the 8 one.
     */
    val jdk8: Boolean = false,
    val packSha256: String? = null,
    /** Where this pack came from: `assets` or `download`. Written into the manifest. */
    val source: String? = null,
) {
    /**
     * The spec the Rust seal takes, as the JSON it parses into `RuntimeSpec`.
     * The field names are the Rust struct's, so nothing has to be renamed on the
     * way across.
     */
    fun specJson(): String = buildString {
        append("{\"id\":\"").append(escape(id)).append("\",")
        append("\"java_major\":").append(javaMajor).append(',')
        append("\"arch\":\"").append(escape(arch)).append("\",")
        append("\"jdk8\":").append(jdk8).append(',')
        append("\"pack_sha256\":").append(packSha256?.let { "\"" + escape(it) + "\"" } ?: "null").append(',')
        append("\"source\":").append(source?.let { "\"" + escape(it) + "\"" } ?: "null")
        append("}")
    }
}

private fun escape(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

/**
 * The Rust side of an install. Rust checks the id, checks that the java binary is
 * where the spec says it is, writes `runtime.json` atomically and returns the
 * manifest it wrote. The engine never writes that file, so there is one
 * definition of "installed" in the tree and it lives in Rust.
 */
fun interface RuntimeSeal {
    /** [specJson] is [RuntimePack.specJson]; the return value is the manifest JSON. */
    fun seal(runtimesRoot: String, id: String, specJson: String): String
}

/** What an install has done so far, in the shape the game install reports. */
data class RuntimeInstallProgress(
    val bytesDone: Long,
    val bytesTotal: Long,
    val percentBp: Int,
    val tasksDone: Int,
    val tasksTotal: Int,
    val tasksFailed: Int,
    val current: String?,
    val finished: Boolean,
) {
    val fraction: Float get() = (percentBp / 10_000f).coerceIn(0f, 1f)
}

class RuntimeInstallException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** A runtime directory that carries a manifest, so discovery counts it. */
data class InstalledRuntime(
    val id: String,
    val root: File,
    /** What the engine gets as `java.home`: the runtime root, or its `jre/` child. */
    val javaHome: File,
)

/**
 * Installs a runtime pack under `root/<id>/`.
 *
 * The order is the whole point. Everything is unpacked into `<id>.partial`, the
 * directory takes its real name only when the unpack finished, and the
 * `runtime.json` manifest is written last, by Rust. A directory without that
 * manifest is not installed as far as discovery is concerned, so an interrupted
 * install can never be launched: the old launcher's bug was writing the marker
 * first and unpacking after it.
 *
 * The packs carry symlinks (the 21 pack has 133 of them, all relative, for
 * example `legal/jdk.management/LICENSE -> ../java.base/LICENSE`), so an install
 * that skips them produces a directory that looks complete and fails inside
 * `dlopen`. A symlink that cannot be created fails the install rather than
 * being skipped.
 */
object RuntimeInstaller {

    const val RUNTIME_MANIFEST: String = "runtime.json"

    fun runtimeDir(root: File, id: String): File = File(root, id)

    fun isInstalled(root: File, id: String): Boolean =
        File(runtimeDir(root, id), RUNTIME_MANIFEST).isFile

    /**
     * Installs [pack] under [root], streaming each file through [open], which
     * returns the pack file's bytes: an asset stream for a bundled runtime, a
     * downloaded file for an on-demand one. The bytes are hashed as they stream,
     * so a pack that does not match the pinned sha256 is rejected after it has
     * been unpacked into the staging directory, which is then thrown away.
     *
     * An install that finds the runtime already installed does nothing and
     * reports one finished progress.
     */
    fun install(
        root: File,
        pack: RuntimePack,
        open: (String) -> InputStream,
        seal: RuntimeSeal,
        onProgress: (RuntimeInstallProgress) -> Unit = {},
    ): InstalledRuntime {
        require(pack.id.matches(Regex("[a-z0-9]+"))) { "bad runtime id: ${pack.id}" }
        require(pack.files.isNotEmpty()) { "runtime ${pack.id} has no files" }

        val target = runtimeDir(root, pack.id)
        if (isInstalled(root, pack.id)) {
            onProgress(
                RuntimeInstallProgress(
                    bytesDone = 0,
                    bytesTotal = 0,
                    percentBp = 10_000,
                    tasksDone = 0,
                    tasksTotal = 0,
                    tasksFailed = 0,
                    current = null,
                    finished = true,
                )
            )
            return InstalledRuntime(pack.id, target, javaHome(target, pack.jdk8))
        }

        if (!root.isDirectory && !root.mkdirs()) {
            throw RuntimeInstallException("cannot create the runtimes directory $root")
        }
        val staging = File(root, "${pack.id}.partial")
        staging.deleteRecursively()
        if (!staging.mkdirs()) {
            throw RuntimeInstallException("cannot create the staging directory $staging")
        }

        val files = pack.files.sortedBy { if (it.name.startsWith("bin-")) 1 else 0 }
        val bytesTotal = files.sumOf { it.size }
        var bytesBefore = 0L
        var bytesDone = 0L
        var filesDone = 0

        fun emit(current: String?, finished: Boolean = false) {
            val bp = if (bytesTotal <= 0) 10_000 else ((bytesDone * 10_000) / bytesTotal).toInt()
            onProgress(
                RuntimeInstallProgress(
                    bytesDone = bytesDone,
                    bytesTotal = bytesTotal,
                    percentBp = bp.coerceIn(0, 10_000),
                    tasksDone = filesDone,
                    tasksTotal = files.size,
                    tasksFailed = 0,
                    current = current,
                    finished = finished,
                )
            )
        }

        try {
            for (file in files) {
                val counted = CountingDigestStream(open(file.name))
                try {
                    XZCompressorInputStream(counted).use { xz ->
                        val tar = TarArchiveInputStream(xz)
                        while (true) {
                            val entry = tar.nextEntry ?: break
                            writeEntry(tar, entry, staging)
                            bytesDone = bytesBefore + counted.count
                            emit(file.name)
                        }
                        // The tar reader stops at the end-of-archive marker, which is
                        // before the end of the xz stream. Read the rest so the size
                        // and the digest cover the whole file.
                        val sink = ByteArray(64 * 1024)
                        while (xz.read(sink) >= 0) {
                            bytesDone = bytesBefore + counted.count
                        }
                    }
                } finally {
                    counted.close()
                }
                if (counted.count != file.size) {
                    throw RuntimeInstallException(
                        "${file.name}: expected ${file.size} bytes, read ${counted.count}"
                    )
                }
                val actual = counted.sha256()
                if (!actual.equals(file.sha256, ignoreCase = true)) {
                    throw RuntimeInstallException(
                        "${file.name}: sha256 $actual does not match the pinned ${file.sha256}"
                    )
                }
                bytesBefore += file.size
                bytesDone = bytesBefore
                filesDone += 1
                emit(file.name)
            }

            // The directory takes its real name first, then Rust seals it: the id
            // check, the java-binary check and the atomic runtime.json write are all
            // Rust's. Between the rename and the seal the directory has no manifest,
            // so discovery does not count it as installed, and a seal that refuses
            // leaves nothing behind for a later launch to trip over.
            if (target.exists() && !target.deleteRecursively()) {
                throw RuntimeInstallException("cannot clear the half-unpacked $target")
            }
            if (!staging.renameTo(target)) {
                throw RuntimeInstallException("cannot move $staging to $target")
            }
            try {
                val reply = seal.seal(root.absolutePath, pack.id, pack.specJson())
                if (!sealSaidOk(reply)) {
                    throw RuntimeInstallException(
                        "${pack.id}: the seal refused it: ${sealMessage(reply)}"
                    )
                }
            } catch (error: Throwable) {
                target.deleteRecursively()
                throw error
            }
            emit(null, finished = true)
            return InstalledRuntime(pack.id, target, javaHome(target, pack.jdk8))
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun javaHome(dir: File, jdk8: Boolean): File = if (jdk8) File(dir, "jre") else dir

    private fun writeEntry(tar: TarArchiveInputStream, entry: TarArchiveEntry, root: File) {
        val name = entry.name.replace('\\', '/').removePrefix("./").trimEnd('/')
        if (name.isEmpty() || name == ".") return
        val parts = name.split('/')
        if (parts.any { it.isEmpty() || it == ".." }) {
            throw RuntimeInstallException("unsafe entry name: ${entry.name}")
        }
        val target = File(root, name)
        when {
            entry.isDirectory -> {
                if (!target.isDirectory && !target.mkdirs()) {
                    throw RuntimeInstallException("cannot create $name")
                }
            }
            entry.isSymbolicLink -> {
                target.parentFile?.mkdirs()
                Files.deleteIfExists(target.toPath())
                try {
                    Files.createSymbolicLink(target.toPath(), Paths.get(entry.linkName))
                } catch (error: Exception) {
                    throw RuntimeInstallException(
                        "cannot create the symlink $name -> ${entry.linkName}",
                        error,
                    )
                }
            }
            entry.isLink -> {
                val source = File(root, entry.linkName.replace('\\', '/').removePrefix("./"))
                if (!source.isFile) {
                    throw RuntimeInstallException("hard link $name points at a missing ${entry.linkName}")
                }
                target.parentFile?.mkdirs()
                source.copyTo(target, overwrite = true)
            }
            else -> {
                target.parentFile?.mkdirs()
                target.outputStream().use { out -> tar.copyTo(out, 64 * 1024) }
                if (entry.mode and 0b001_000_000 != 0) target.setExecutable(true, false)
            }
        }
    }

    /** Counts the bytes read and hashes the same bytes in one pass. */
    private class CountingDigestStream(private val inner: InputStream) : InputStream() {
        var count: Long = 0L
            private set
        private val digest = MessageDigest.getInstance("SHA-256")

        override fun read(): Int {
            val byte = inner.read()
            if (byte >= 0) {
                count += 1
                digest.update(byte.toByte())
            }
            return byte
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val read = inner.read(buffer, offset, length)
            if (read > 0) {
                count += read
                digest.update(buffer, offset, read)
            }
            return read
        }

        override fun available(): Int = inner.available()

        override fun close() = inner.close()

        fun sha256(): String = digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }
}

/**
 * Whether a seal reply says the runtime was sealed. Rust answers `{"ok":true,...}`
 * or `{"ok":false,"error":"..."}`, and the engine reads that itself so no caller
 * can forget to: a refusal that looked like a successful install would be the worst
 * failure in this path, because the next launch would trust the directory.
 */
internal fun sealSaidOk(reply: String): Boolean = jsonField(reply, "ok") == "true"

/** Rust's own words from a refusing seal. */
internal fun sealMessage(reply: String): String =
    jsonField(reply, "error")?.let(::unquote) ?: reply.take(300)

/**
 * The value of a top-level field in a flat JSON object, as its literal text. Only
 * used for the seal's reply, which is why it handles no nesting beyond skipping it.
 */
internal fun jsonField(json: String, field: String): String? {
    var depth = 0
    var index = 0
    var inString = false
    var escaped = false
    var stringStart = -1
    var stringDepth = -1
    while (index < json.length) {
        val char = json[index]
        if (inString) {
            when {
                escaped -> escaped = false
                char == '\\' -> escaped = true
                char == '"' -> {
                    inString = false
                    stringDepth = depth
                }
            }
            index++
            continue
        }
        when (char) {
            '"' -> {
                inString = true
                stringStart = index
            }
            '{', '[' -> depth++
            '}', ']' -> depth--
            ':' -> {
                if (depth == 1 && stringDepth == 1 && stringStart >= 0) {
                    val name = json.substring(stringStart + 1, index - 1)
                    if (name == field) return readLiteral(json, index + 1)
                }
            }
        }
        index++
    }
    return null
}

private fun readLiteral(json: String, from: Int): String {
    var index = from
    while (index < json.length && json[index] == ' ') index++
    if (index < json.length && json[index] == '"') {
        val start = index
        index++
        var escaped = false
        while (index < json.length) {
            val char = json[index]
            when {
                escaped -> escaped = false
                char == '\\' -> escaped = true
                char == '"' -> return json.substring(start, index + 1)
            }
            index++
        }
        return json.substring(start)
    }
    val start = index
    while (index < json.length && json[index] != ',' && json[index] != '}') index++
    return json.substring(start, index).trim()
}

private fun unquote(value: String): String =
    if (value.length >= 2 && value.startsWith('"') && value.endsWith('"')) {
        value.substring(1, value.length - 1).replace("\\\"", "\"").replace("\\\\", "\\")
    } else {
        value
    }
