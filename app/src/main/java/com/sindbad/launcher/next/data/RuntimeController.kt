package com.sindbad.launcher.next.data

import android.content.Context
import android.os.Build
import com.sindbad.engine.runtime.MissingRuntimePack
import com.sindbad.engine.runtime.RuntimeInstallProgress
import com.sindbad.engine.runtime.RuntimeInstaller
import com.sindbad.engine.runtime.RuntimePacks
import com.sindbad.launcher.next.BuildConfig
import com.sindbad.launcher.next.core.CoreJson
import com.sindbad.launcher.next.core.RuntimeRow
import com.sindbad.launcher.next.core.RustCore
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.json.JSONObject

/**
 * The runtimes the launcher can have, and the install of one.
 *
 * Rust decides what counts as installed, so the list always comes from
 * `nativeRuntimeList` rather than from anything this class remembers. The engine
 * streams and unpacks the packs; the seal goes through Rust, and a seal that
 * refuses is turned into a failure here instead of being ignored.
 */
class RuntimeController(private val context: Context) {

    val root: File = File(context.filesDir, "runtimes")

    val ids: List<String> = RuntimePacks.ids

    fun abi(): String = Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"

    fun installed(): List<RuntimeRow> =
        CoreJson.parseRuntimes(RustCore.nativeRuntimeList(root.path))

    fun isBundled(id: String): Boolean = RuntimePacks.bundled.contains(id)

    /**
     * Whether this build carries the pack, which is not the same question as
     * whether the pack is one of the two we ship: a download-mode build carries
     * none of them. The label on the screen has to follow the build.
     */
    fun shipsWithApp(id: String): Boolean =
        com.sindbad.launcher.next.BuildConfig.PACK_MODE == "assets" && isBundled(id)

    /** The packed bytes for this device, as a label, or null when there is no pack. */
    fun packedLabel(id: String): String? = try {
        val pack = RuntimePacks.forDevice(id, abi())
        RustCore.nativeFormatBytes(pack.files.sumOf { it.size })
    } catch (error: MissingRuntimePack) {
        null
    }

    /** True when this device has a pack for the runtime at all. */
    fun hasPack(id: String): Boolean = try {
        RuntimePacks.forDevice(id, abi())
        true
    } catch (error: MissingRuntimePack) {
        false
    }

    fun install(id: String, onProgress: (RuntimeInstallProgress) -> Unit) {
        val pack = RuntimePacks.forDevice(id, abi())
        // A `download` build has no pack in its assets, so the same install reads the
        // same file from the pinned release instead. One code path, two streams.
        val bundled = BuildConfig.PACK_MODE == "assets" && isBundled(id)
        val open: (String) -> InputStream = { name ->
            if (bundled) {
                context.assets.open("${RuntimePacks.assetDir(id)}/$name")
            } else {
                MinecraftNet.openStream(RuntimePacks.downloadUrl(id, name)).inputStream
            }
        }
        RuntimeInstaller.install(
            root = root,
            pack = pack,
            open = open,
            seal = { runtimesRoot, runtimeId, spec ->
                // Before the seal, not after: the seal is what makes the plan treat this
                // runtime as usable, and a runtime whose libraries cannot load on this
                // device must never reach that state.
                RuntimeAbi.requireUsable(File(runtimesRoot, runtimeId), abi())
                val reply = RustCore.nativeRuntimeSeal(runtimesRoot, runtimeId, spec)
                val json = JSONObject(reply)
                if (!json.optBoolean("ok", false)) {
                    throw IOException(
                        json.optString("error", "the runtime seal refused ${runtimeId}"),
                    )
                }
                reply
            },
            onProgress = onProgress,
        )
    }
}
