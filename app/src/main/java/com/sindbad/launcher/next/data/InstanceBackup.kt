package com.sindbad.launcher.next.data

import java.io.File
import java.io.InputStream
import java.io.OutputStream

/** What a restore produced. */
sealed interface RestoreResult {
    data class Done(val instanceId: String, val name: String, val files: Int) : RestoreResult

    /** The archive is not one of ours, or is damaged, or is a schema we do not know. */
    data class Invalid(val detail: String) : RestoreResult

    data class Failed(val detail: String) : RestoreResult
}

/**
 * Backing up one instance, and restoring one into a new instance.
 *
 * A restore never writes over an instance that exists. It creates a new one beside
 * it, so the worst a bad archive can do is add an instance that is wrong, and the
 * instance a person was already playing is still there. That is also why the name
 * says "(restored)": two instances with one name and no way to tell them apart is
 * its own kind of damage.
 *
 * The archive format and every rule about what a restore will write are in
 * [BackupArchive], which is where the tests are. This class is the thin part that
 * knows about the instance store.
 */
class InstanceBackup(private val store: InstanceStore) {

    fun create(instanceId: String, out: OutputStream): BackupResult {
        val config = runCatching { store.config(instanceId) }.getOrNull()
        val name = config?.optString("name")?.takeIf { it.isNotBlank() } ?: instanceId
        val version = config?.optString("versionId").orEmpty()
        return BackupArchive.write(
            instanceDir = File(store.root, instanceId),
            gameDir = store.gameDir(instanceId),
            instanceName = name,
            versionId = version,
            out = out,
        )
    }

    /**
     * Restores an archive that has already been copied to a file.
     *
     * The copy exists because a picker hands back a stream that cannot be read
     * twice, and the manifest has to be read before anything is written: an
     * archive from another launcher, or from a newer schema, is refused before the
     * first file lands rather than after half of it.
     */
    fun restore(archive: File, suffix: String = "restored"): RestoreResult {
        val manifest = runCatching { archive.inputStream().use { BackupArchive.manifest(it) } }
            .getOrNull() ?: return RestoreResult.Invalid("this file is not a Sindbad backup")

        val schema = BackupArchive.schemaOf(manifest)
        if (schema != BackupArchive.SCHEMA) {
            return RestoreResult.Invalid("backup schema $schema, this build reads ${BackupArchive.SCHEMA}")
        }

        val original = BackupArchive.nameOf(manifest)
        val version = BackupArchive.versionOf(manifest)
        val newName = "$original ($suffix)"

        val created = runCatching { store.create(newName, version.ifBlank { "unknown" }) }
            .getOrElse { return RestoreResult.Failed(it.message ?: it.toString()) }

        val target = File(store.root, created.id)
        val extracted = runCatching { archive.inputStream().use { BackupArchive.extract(it, target) } }
            .getOrElse { RestoreResult.Failed(it.message ?: it.toString()) }
        if (extracted !is BackupResult.Done) {
            return when (extracted) {
                is BackupResult.Invalid -> RestoreResult.Invalid(extracted.detail)
                is BackupResult.Failed -> RestoreResult.Failed(extracted.detail)
                else -> RestoreResult.Failed("the restore did not finish")
            }
        }

        // The backup carried the old instance's config, which names the old id and
        // the old name. Both are wrong in this folder, and a config whose id does
        // not match its folder is one the store refuses to save later.
        runCatching {
            val config = store.config(created.id)
            config.put("id", created.id)
            config.put("name", newName)
            store.save(created.id, config)
        }

        return RestoreResult.Done(created.id, newName, extracted.files)
    }

    /** Copies a picker's stream somewhere it can be read twice. */
    fun stage(input: InputStream, tempDir: File): File? = runCatching {
        tempDir.mkdirs()
        val file = File(tempDir, "restore-${System.currentTimeMillis()}.zip")
        input.use { source -> file.outputStream().use { target -> source.copyTo(target) } }
        file
    }.getOrNull()
}
