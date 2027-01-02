package com.sindbad.launcher.next.data

import com.sindbad.launcher.next.core.CoreJson
import com.sindbad.launcher.next.core.InstallPlan
import org.json.JSONObject

/**
 * The request the core's loader install takes, and how to read what comes back.
 *
 * The division of labour is the same as a vanilla install: the app fetches the
 * profile, because the app is what already fetched the version json and the asset
 * index, and the core decides. This file is the seam, and it is the only place
 * that knows the wire names.
 */
data class LoaderInstallRequest(
    val arch: String,
    val instanceRoot: String,
    val loader: ModLoader,
    val loaderVersion: String,
    val baseVersionId: String,
    /** The loader's version json exactly as the service served it. */
    val profileJson: String,
    /** The installed base version's own json, from versions/<id>/<id>.json. */
    val parentVersionJson: String,
    /** Empty string means no asset index yet, which the core treats as none. */
    val assetIndexJson: String,
) {
    fun toJson(): String = JSONObject()
        .put("arch", arch)
        .put("instanceRoot", instanceRoot)
        .put("loaderId", loader.id)
        .put("loaderVersion", loaderVersion)
        .put("baseVersionId", baseVersionId)
        .put("profileJson", profileJson)
        .put("parentVersionJson", parentVersionJson)
        .put("assetIndexJson", assetIndexJson)
        .toString()
}

/** What the merge produced, so a screen can say what it made rather than "done". */
data class MergedProfile(
    val id: String,
    val versionDir: String,
    val mainClass: String,
    val libraries: Int,
)

sealed interface LoaderInstallReply {
    /**
     * The same plan shape the downloader already consumes, plus the merged profile.
     *
     * [planJson] is the plan object exactly as the core wrote it, because the
     * download session is opened from that document. Re-serialising the parsed plan
     * here would be a second way to write the same bytes, and the two would
     * eventually disagree.
     */
    data class Ready(
        val plan: InstallPlan,
        val planJson: String,
        val merged: MergedProfile,
    ) : LoaderInstallReply

    /**
     * The core refused. [diagnostic] is the core's own string: it goes to the log
     * and the report, never to the screen. What a person reads is chosen from
     * [kind], from this app's strings, because copy has one owner.
     *
     * [kind] is null when the core named a kind this app does not know. That is not
     * silently mapped onto a known one: guessing would put the wrong sentence on a
     * real failure.
     */
    data class Failed(val kind: LoaderFailure?, val diagnostic: String) : LoaderInstallReply
}

object LoaderInstall {

    fun parseReply(json: String): LoaderInstallReply {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return LoaderInstallReply.Failed(null, json.take(300))
        if (!root.optBoolean("ok", false)) {
            return LoaderInstallReply.Failed(
                kind = kindOf(root.optString("kind")),
                diagnostic = root.optString("error"),
            )
        }
        val plan = runCatching { CoreJson.parseInstallPlan(json) }
            .getOrElse { return LoaderInstallReply.Failed(null, it.message.orEmpty()) }
        val planJson = runCatching { root.getJSONObject("plan").toString() }
            .getOrElse { return LoaderInstallReply.Failed(null, it.message.orEmpty()) }
        val merged = root.optJSONObject("merged")
        return LoaderInstallReply.Ready(
            plan = plan,
            planJson = planJson,
            merged = MergedProfile(
                id = merged?.optString("id").orEmpty(),
                versionDir = merged?.optString("versionDir").orEmpty(),
                mainClass = merged?.optString("mainClass").orEmpty(),
                libraries = merged?.optInt("libraries", 0) ?: 0,
            ),
        )
    }

    /** The core's kind string, mapped to this app's name for it. Null if unknown. */
    fun kindOf(kind: String): LoaderFailure? = when (kind) {
        "parent_missing" -> LoaderFailure.ParentNotInstalled
        "profile_invalid" -> LoaderFailure.ProfileInvalid
        "library_without_artifact" -> LoaderFailure.LibraryWithoutUrl
        "main_class_missing" -> LoaderFailure.MissingMainClass
        "write_failed" -> LoaderFailure.WriteFailed
        else -> null
    }
}

/**
 * Where a loader install has got to, for the screen.
 *
 * There is no second download path behind this: the contract says the loader
 * install returns the same plan shape as a vanilla install, so [Downloading] is
 * fed by the same downloader, the same resume and the same hashing. What is new
 * is only that a refusal can name which of the core's kinds it was.
 */
sealed interface LoaderInstallState {
    /** A build is chosen; nothing has been asked of the core. */
    data object Chosen : LoaderInstallState

    /** The core is merging the profile with the base version. */
    data object Building : LoaderInstallState

    data class Downloading(val bytesDone: Long, val bytesTotal: Long) : LoaderInstallState

    data class Failed(val failure: LoaderFailure?, val diagnostic: String) : LoaderInstallState

    /** The loader's profile could not be fetched: the connection, not the profile. */
    data class Unreachable(val detail: String) : LoaderInstallState

    /**
     * [pointed] says whether the instance was moved onto the loader version. False
     * means the files are installed and the instance still starts what it started
     * before, which the screen says rather than showing a success it did not have.
     */
    data class Installed(val merged: MergedProfile, val pointed: Boolean) : LoaderInstallState
}

/**
 * Moving an instance onto the version a loader install produced.
 *
 * Two fields, and both are needed: `versionId` is what the instance says it is and
 * `versionDirName` is the folder under `versions/`, and a rename moves them
 * together. Writing one and not the other is how an instance ends up naming a
 * version whose folder does not exist.
 *
 * Kept out of the screen so the one interesting property can be tested without a
 * device: every other field of the config survives.
 */
object LoaderPointing {
    fun apply(config: JSONObject, merged: MergedProfile): JSONObject {
        config.put("versionId", merged.id)
        config.put("versionDirName", merged.versionDir)
        return config
    }
}
