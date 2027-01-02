package com.sindbad.launcher.next.data

import org.json.JSONObject
import java.io.File
import java.io.InputStream

/** One control layout file the launcher can hand to the engine. */
data class LayoutFile(
    val name: String,
    /** The absolute path, which is what the plan's `control_layout` carries. */
    val path: String,
    val sizeBytes: Long,
    val modifiedAt: Long,
)

/** What saving a layout came back with. */
enum class LayoutSave {
    Done,
    NameTaken,

    /** Not a file name, or not JSON: the engine would refuse it later otherwise. */
    Refused,
}

/**
 * The control layouts a person can choose from.
 *
 * The launcher keeps them as files in one folder and hands the engine a path,
 * because that is what the launch target's `control_layout` is: a path. Keeping
 * them as files rather than rows in a database means a layout can be shared,
 * copied between phones and edited by hand, which is how people actually pass
 * these around.
 *
 * What this class does not do is interpret a layout. The format is the engine's,
 * and a screen that drew buttons from a schema it invented would be a second
 * format that only this app understands. So the only check here is that the file
 * is JSON: enough to refuse a photo someone picked by mistake, and no more.
 */
class ControlLayouts(private val dir: File) {

    fun list(): List<LayoutFile> {
        if (!dir.isDirectory) return emptyList()
        return dir.listFiles().orEmpty()
            .filter { it.isFile && it.name.endsWith(".json", ignoreCase = true) }
            .sortedBy { it.name.lowercase() }
            .map { file ->
                LayoutFile(
                    name = file.name,
                    path = file.absolutePath,
                    sizeBytes = file.length(),
                    modifiedAt = file.lastModified(),
                )
            }
    }

    fun import(name: String, bytes: InputStream): LayoutSave {
        val safe = plainName(name.substringAfterLast('/').substringAfterLast('\\').trim()) ?: return LayoutSave.Refused
        val fileName = if (safe.endsWith(".json", ignoreCase = true)) safe else "$safe.json"
        val text = runCatching { bytes.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            ?: return LayoutSave.Refused
        if (runCatching { JSONObject(text) }.isFailure) return LayoutSave.Refused
        val target = File(dir, fileName)
        if (target.exists()) return LayoutSave.NameTaken
        return runCatching {
            dir.mkdirs()
            target.writeText(text)
            LayoutSave.Done
        }.getOrDefault(LayoutSave.Refused)
    }

    fun remove(name: String): Boolean {
        val safe = plainName(name) ?: return false
        val file = File(dir, safe)
        if (!file.isFile) return false
        return runCatching { file.delete() }.getOrDefault(false)
    }

    private fun plainName(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty() || trimmed == "." || trimmed == "..") return null
        if (trimmed.contains('/') || trimmed.contains('\\')) return null
        return trimmed
    }

    companion object {
        /** The folder layouts live in, under the launcher's files. */
        fun dirFor(filesDir: File): File = File(filesDir, "controls")
    }
}
