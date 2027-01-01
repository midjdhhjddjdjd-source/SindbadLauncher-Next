package com.sindbad.launcher.next.data

import android.app.ActivityManager
import android.content.Context
import com.sindbad.launcher.next.core.CoreJson
import com.sindbad.launcher.next.core.InstanceRow
import com.sindbad.launcher.next.core.RustCore
import java.io.File
import java.time.Instant

/**
 * Instances live under the app's private files directory. Creating, listing and
 * measuring them is done by the Rust core; this class only supplies the root.
 */
class InstanceStore(private val context: Context) {

    val root: File
        get() = File(context.filesDir.absolutePath.trimEnd('/'), "instances").apply { mkdirs() }

    fun list(): List<InstanceRow> = CoreJson.parseInstances(RustCore.nativeInstanceList(root.path))

    fun create(name: String, versionId: String): InstanceRow = CoreJson.parseCreatedInstance(
        RustCore.nativeInstanceCreate(
            root.path,
            name,
            versionId,
            deviceRamMb(),
            Instant.now().toString(),
        ),
    )

    /** One install per Minecraft version, named so the card title is not just the version. */
    fun findOrCreate(versionId: String): InstanceRow {
        list().firstOrNull { it.versionId == versionId }?.let { return it }
        return create("Minecraft $versionId", versionId)
    }

    fun gameDir(instanceId: String): File = File(root, "$instanceId/minecraft")

    fun sizeLabel(instanceId: String): String =
        CoreJson.parseSize(RustCore.nativeInstanceSize(root.path, instanceId)).second

    /**
     * The bytes the install planned, as recorded when it finished, or null when
     * there is no record. Shown beside the on-disk size, never instead of it: the
     * two differ because a directory carries entries a download plan does not.
     */
    fun plannedLabel(instanceId: String): String? {
        val file = File(gameDir(instanceId), "install-bytes.json")
        if (!file.isFile) return null
        val planned = runCatching {
            org.json.JSONObject(file.readText()).optLong("planned", 0)
        }.getOrDefault(0)
        return if (planned > 0) RustCore.nativeFormatBytes(planned) else null
    }

    /** Total device RAM in MB, the number the 3 GB profile is chosen from. */
    fun deviceRamMb(): Long {
        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val info = ActivityManager.MemoryInfo()
        manager.getMemoryInfo(info)
        return info.totalMem / (1024L * 1024L)
    }
}
