package com.sindbad.launcher.next.data

import java.io.File
import java.io.InputStream

/** One file in an instance's mods folder. */
data class ModEntry(
    /** The name on disk, which is what every change is made against. */
    val name: String,
    /** The name without the suffix that says whether the game will load it. */
    val displayName: String,
    val enabled: Boolean,
    val sizeBytes: Long,
    val modifiedAt: Long,
)

/** What a change to a mod file came back with, so a screen can say which. */
enum class ModChange {
    Done,

    /** The file the change named is not there any more. */
    NotFound,

    /** A different file already has the name this change would give it. */
    NameTaken,

    /** The change was refused: a name that is not a plain file name, or the disk. */
    Refused,
}

/**
 * The mods folder: what is in it, and the two things a launcher can do to a file
 * without opening it.
 *
 * Enabling and disabling is a rename with a `.disabled` suffix rather than a move
 * or a database. The game loads every `.jar` in this folder and ignores anything
 * else, so a renamed file is off without being deleted, and a person who opens the
 * folder in a file manager sees exactly what the launcher says. A list that lived
 * in a database would be a second truth, and the two would disagree the first time
 * someone copied a jar in by hand.
 *
 * The folder is reached through a function so this can be tested on a temporary
 * directory, which is where every rule below is actually checked.
 */
class ModFiles(private val gameDir: (String) -> File) {

    constructor(store: InstanceStore) : this({ instanceId -> store.gameDir(instanceId) })

    fun list(instanceId: String): List<ModEntry> {
        val dir = modsDir(instanceId)
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles().orEmpty()
            .filter { it.isFile && isModName(it.name) }
            .sortedBy { displayName(it.name).lowercase() }
            .map { file ->
                ModEntry(
                    name = file.name,
                    displayName = displayName(file.name),
                    enabled = isEnabledName(file.name),
                    sizeBytes = file.length(),
                    modifiedAt = file.lastModified(),
                )
            }
    }

    /**
     * Turns a mod on or off by renaming it.
     *
     * A target name that is already taken is [ModChange.NameTaken] rather than an
     * overwrite: two jars cannot share a name, and silently replacing one would
     * delete a mod the person did not ask to lose.
     */
    fun setEnabled(instanceId: String, name: String, enabled: Boolean): ModChange {
        val safe = plainName(name) ?: return ModChange.Refused
        val dir = modsDir(instanceId)
        val source = File(dir, safe)
        if (!source.isFile) return ModChange.NotFound
        val target = File(dir, if (enabled) "${displayName(safe)}.jar" else "${displayName(safe)}.jar$DISABLED")
        if (target.name == source.name) return ModChange.Done
        if (target.exists()) return ModChange.NameTaken
        return if (source.renameTo(target)) ModChange.Done else ModChange.Refused
    }

    fun remove(instanceId: String, name: String): ModChange {
        val safe = plainName(name) ?: return ModChange.Refused
        val file = File(modsDir(instanceId), safe)
        if (!file.isFile) return ModChange.NotFound
        return if (file.delete()) ModChange.Done else ModChange.Refused
    }

    /**
     * Copies a mod the person picked into the folder.
     *
     * The name is reduced to a file name first, and it has to end in `.jar`: a
     * picker can hand back anything, and a "mod" that writes outside the folder or
     * that the game will never load is worse than a refusal.
     */
    fun add(instanceId: String, name: String, bytes: InputStream): ModChange {
        val safe = plainName(name.substringAfterLast('/').substringAfterLast('\\').trim())
            ?: return ModChange.Refused
        if (!safe.endsWith(".jar", ignoreCase = true)) return ModChange.Refused
        val dir = modsDir(instanceId)
        val target = File(dir, safe)
        if (target.exists()) return ModChange.NameTaken
        return runCatching {
            dir.mkdirs()
            bytes.use { input -> target.outputStream().use { output -> input.copyTo(output) } }
            ModChange.Done
        }.getOrDefault(ModChange.Refused)
    }

    private fun modsDir(instanceId: String): File = File(gameDir(instanceId), "mods")

    private fun isModName(name: String): Boolean {
        val lower = name.lowercase()
        return lower.endsWith(".jar") || lower.endsWith(".jar$DISABLED")
    }

    private fun isEnabledName(name: String): Boolean =
        name.lowercase().endsWith(".jar")

    private fun displayName(name: String): String {
        var value = name
        if (value.lowercase().endsWith(DISABLED)) value = value.dropLast(DISABLED.length)
        if (value.lowercase().endsWith(".jar")) value = value.dropLast(4)
        return value
    }

    /**
     * A plain file name, or null.
     *
     * Everything a change is made against passes through here, so no name can reach
     * outside the mods folder: not one with a slash in it, not `..`, not an empty
     * name.
     */
    private fun plainName(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return null
        if (trimmed.contains('/') || trimmed.contains('\\')) return null
        return trimmed
    }

    companion object {
        const val DISABLED = ".disabled"

        /**
         * Whether an instance's version is one a loader produced.
         *
         * The ids the loaders give their merged versions all say so, and that is
         * the only evidence the app has without opening the version json: a Fabric
         * install is `fabric-loader-<loader>-<game>`, Quilt the same with its own
         * prefix, and NeoForge `neoforge-<version>`. If this says no, the mods
         * screen says that mods will not load rather than letting somebody fill a
         * folder that nothing reads.
         */
        fun looksLikeLoaderVersion(versionId: String): Boolean {
            val id = versionId.lowercase()
            return id.startsWith("fabric-loader-") ||
                id.startsWith("quilt-loader-") ||
                id.startsWith("neoforge-")
        }
    }
}
