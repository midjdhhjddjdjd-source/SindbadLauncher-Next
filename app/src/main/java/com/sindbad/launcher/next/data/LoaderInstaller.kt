package com.sindbad.launcher.next.data

import com.sindbad.launcher.next.core.RustCore
import java.io.File

/**
 * The call site for the core's loader install.
 *
 * Three things live here and nowhere else: the base version's json is read from
 * the instance's own versions folder, the request is built, and the core's answer
 * is read. The core names the merged version: its id is
 * `fabric-loader-<loaderVersion>-<baseVersion>`, predictable from what the picker
 * showed, and deriving it here as well is how the two would end up disagreeing.
 *
 * Two things the core does that a reader of this file should expect rather than be
 * surprised by: `versions/<id>/<id>.json` is the profile as published with its id
 * rewritten and `inheritsFrom` naming the base, so a person who opens it sees the
 * chain, while the plan carries the merged manifest with no `inheritsFrom` at all,
 * because the engine would otherwise go looking for a parent it cannot see. The
 * two files differ on purpose.
 *
 * The core call is injected so the whole path can be tested without a device or a
 * native library: the tests hand in a fake and assert what the core was asked.
 */
class LoaderInstaller(
    private val call: (String) -> String = { request -> RustCore.nativeLoaderInstallPlan(request) },
) {

    /**
     * The base version's own json, or null when that version is not installed.
     *
     * This is checked before the core is called, so the commonest refusal costs
     * nothing and reads the same whether or not the core is there.
     */
    fun parentJson(gameDir: File, baseVersionId: String): String? {
        val file = File(File(gameDir, "versions/$baseVersionId"), "$baseVersionId.json")
        if (!file.isFile) return null
        return runCatching { file.readText() }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun plan(
        instanceRoot: File,
        gameDir: File,
        baseVersionId: String,
        loader: ModLoader,
        loaderVersion: String,
        profileJson: String,
        assetIndexJson: String,
        arch: String,
    ): LoaderInstallReply {
        val parent = parentJson(gameDir, baseVersionId)
            ?: return LoaderInstallReply.Failed(
                LoaderFailure.ParentNotInstalled,
                "versions/$baseVersionId/$baseVersionId.json is not installed",
            )
        val request = LoaderInstallRequest(
            arch = arch,
            instanceRoot = instanceRoot.path,
            loader = loader,
            loaderVersion = loaderVersion,
            baseVersionId = baseVersionId,
            profileJson = profileJson,
            parentVersionJson = parent,
            assetIndexJson = assetIndexJson,
        )
        return LoaderInstall.parseReply(call(request.toJson()))
    }
}
