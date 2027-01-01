package com.sindbad.launcher.next.data

import android.app.ActivityManager
import android.content.Context
import com.sindbad.launcher.next.core.CoreJson
import com.sindbad.launcher.next.core.InstanceRow
import com.sindbad.launcher.next.core.RustCore
import java.io.File
import org.json.JSONObject
import java.time.Instant

/**
 * Instances live under the app's private files directory. Creating, listing and
 * measuring them is done by the Rust core; this class only supplies the root.
 */
class InstanceStore(private val context: Context) {

    val root: File
        get() = File(context.filesDir.absolutePath.trimEnd('/'), "instances").apply { mkdirs() }

    fun list(): List<InstanceRow> = CoreJson.parseInstances(RustCore.nativeInstanceList(root.path))

    fun create(name: String, versionId: String, ramMb: Int? = null): InstanceRow {
        val row = CoreJson.parseCreatedInstance(
            RustCore.nativeInstanceCreate(
                root.path,
                name,
                versionId,
                deviceRamMb(),
                Instant.now().toString(),
            ),
        )
        // The core picks a RAM figure from the device; a chosen one is written over
        // it. RAM is stored once, in `settings.ram_mb`, which is the field the plan
        // turns into -Xmx and the field the card reads back. A second copy at the top
        // level used to exist and had to be kept in step by hand.
        if (ramMb != null) {
            val config = config(row.id)
            config.optJSONObject("settings")?.put("ram_mb", ramMb)
            save(row.id, config)
        }
        return row
    }

    /** One install per Minecraft version, named so the card title is not just the version. */
    fun findOrCreate(versionId: String): InstanceRow {
        list().firstOrNull { it.versionId == versionId }?.let { return it }
        return create("Minecraft $versionId", versionId)
    }

    fun gameDir(instanceId: String): File = File(root, "$instanceId/minecraft")

    /** The stored config of one instance, as json, so a screen can edit it without dropping fields. */
    fun config(instanceId: String): JSONObject =
        CoreJson.parseInstanceConfig(RustCore.nativeInstanceGet(root.path, instanceId))

    /** Writes an edited config back. The id inside has to match, or the core refuses. */
    fun save(instanceId: String, config: JSONObject): JSONObject =
        CoreJson.parseInstanceConfig(
            RustCore.nativeInstanceSave(root.path, instanceId, config.toString()),
        )

    /** Renames the instance, its folder, and the version folder with its json and jar. */
    fun rename(instanceId: String, newName: String): JSONObject =
        CoreJson.parseInstanceConfig(RustCore.nativeInstanceRename(root.path, instanceId, newName))

    /** Records a launch, which is what orders the list and what Home shows first. */
    fun markPlayed(instanceId: String) {
        CoreJson.checkOk(
            RustCore.nativeInstanceMarkPlayed(root.path, instanceId, Instant.now().toString()),
        )
    }

    /** Removes the instance and everything under it. */
    fun delete(instanceId: String) {
        CoreJson.checkOk(RustCore.nativeInstanceDelete(root.path, instanceId))
    }

    /** The renderers this build knows, from the core rather than a list here. */
    fun renderers(): List<com.sindbad.launcher.next.core.RendererOption> =
        CoreJson.parseRenderers(RustCore.nativeRenderers())

    /** The client jar of an instance, or null when it has not been installed. */
    fun clientJar(instanceId: String): File? {
        val versionDir = runCatching { config(instanceId).optString("versionDirName") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: instanceId
        val jar = File(gameDir(instanceId), "versions/$versionDir/$versionDir.jar")
        return jar.takeIf { it.isFile }
    }

    /**
     * Applies the graphics backend switch to the instance's options.txt and
     * returns what the core did: written, kept_existing, nothing_to_write or
     * jar_does_not_declare_key. The jar fact comes from here because the core
     * does not open zips; the rule about what to write stays in the core.
     */
    fun applyGraphics(instanceId: String, setting: String): String {
        val declares = clientJar(instanceId)
            ?.let { ClientJarProbe.declaresGraphicsBackend(it) }
            ?: false
        val reply = RustCore.nativeInstanceApplyGraphics(root.path, instanceId, setting, declares)
        return CoreJson.parseGraphicsOutcome(reply)
    }

    /**
     * Versions that are installed on this device: a version folder that actually
     * holds a client jar. That is the list the create dialog offers, so an instance
     * cannot be created for a version the launcher has nothing to launch.
     */
    fun installedVersions(): List<String> = runCatching {
        root.listFiles().orEmpty()
            .filter { it.isDirectory }
            .flatMap { dir -> versionDirs(dir).filter { dirHasJar(it) }.map { it.name } }
            .distinct()
            .sorted()
    }.getOrDefault(emptyList())

    /** Whether this instance has a client jar of its own, so Play can do something. */
    fun hasClientJar(instanceId: String): Boolean =
        versionDirs(File(root, instanceId)).any { dirHasJar(it) }

    private fun versionDirs(instanceDir: File): List<File> =
        File(instanceDir, "minecraft/versions").listFiles().orEmpty().filter { it.isDirectory }

    private fun dirHasJar(dir: File): Boolean =
        dir.listFiles().orEmpty().any { it.isFile && it.name.endsWith(".jar") }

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
