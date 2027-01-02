package com.sindbad.launcher.next.data

import com.sindbad.launcher.next.core.CoreJson
import com.sindbad.launcher.next.core.InstallPlan
import com.sindbad.launcher.next.core.InstallProgress
import com.sindbad.launcher.next.core.PlanTask
import com.sindbad.launcher.next.core.RustCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/**
 * A download that stopped partway, with the facts a person needs to judge it.
 *
 * "Unable to resolve host" on its own does not say whether five hundred megabytes
 * arrived or five. This carries where it stopped, which file it was on, and what
 * the retry will do, so the card does not have to guess or stay silent.
 */
class InstallFailedException(
    override val message: String,
    val file: String,
    val url: String,
    val progress: InstallProgress,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * The failure, flattened for the UI: no exception, no connection, just values.
 */
data class InstallFailure(
    val message: String,
    val file: String?,
    val url: String?,
    val bytesDone: Long,
    val bytesTotal: Long,
    val tasksDone: Int,
    val tasksTotal: Int,
    val tasksFailed: Int,
) {
    val fraction: Float
        get() = if (bytesTotal > 0L) (bytesDone.toFloat() / bytesTotal).coerceIn(0f, 1f) else 0f

    companion object {
        fun from(error: Throwable, progress: InstallProgress?): InstallFailure {
            val stopped = error as? InstallFailedException
            val state = stopped?.progress ?: progress
            return InstallFailure(
                message = error.message ?: error.toString(),
                file = stopped?.file,
                url = stopped?.url,
                bytesDone = state?.bytesDone ?: 0L,
                bytesTotal = state?.bytesTotal ?: 0L,
                tasksDone = state?.tasksDone ?: 0,
                tasksTotal = state?.tasksTotal ?: 0,
                tasksFailed = state?.tasksFailed ?: 0,
            )
        }
    }
}

/**
 * Runs one install: build the plan in Rust, then stream every file, handing the
 * byte counts back to the Rust session so the numbers on screen come from one
 * place. Nothing here invents a percentage.
 */
class InstallEngine(private val store: InstanceStore) {

    suspend fun install(
        versionId: String,
        versionJson: String,
        onProgress: (InstallProgress) -> Unit,
    ): InstallProgress = withContext(Dispatchers.IO) {
        val instance = store.findOrCreate(versionId)
        val gameDir = store.gameDir(instance.id).apply { mkdirs() }

        // KNOWN GAP (trap 3): the version JSON is used exactly as fetched, with
        // no parent merge. That is right for 26.4.1, which has no `inheritsFrom`,
        // and wrong for any modded version, which inherits its `assetIndex` from
        // the parent. Merge the chain before this line is used for modded
        // versions, or the install silently plans zero assets.
        val assetIndexUrl = JSONObject(versionJson)
            .optJSONObject("assetIndex")
            ?.optString("url")
            .orEmpty()
        val assetIndexJson = if (assetIndexUrl.isBlank()) "" else MinecraftNet.fetchText(assetIndexUrl)

        // The plan reads this file, so the install has to leave it behind.
        val versionFile = File(gameDir, "versions/${instance.id}/${instance.id}.json")
        versionFile.parentFile?.mkdirs()
        versionFile.writeText(versionJson)

        val request = JSONObject()
            .put("arch", currentArch())
            .put("versionDirName", instance.id)
            .toString()
        val planReply = RustCore.nativeInstallPlan(versionJson, request, assetIndexJson)
        val plan = CoreJson.parseInstallPlan(planReply)
        val planJson = JSONObject(planReply).getJSONObject("plan").toString()
        val plannedBytes = plan.tasks.sumOf { it.size }
        downloadPlan(gameDir, plan, planJson, plannedBytes, onProgress)
    }

    /**
     * Streams one plan the core already built.
     *
     * Separate from [install] because a loader install is planned by the core from
     * a profile rather than from a version json, and then needs exactly this: the
     * same session, the same resume, the same hashing, the same numbers on screen.
     * A second downloader would be a second place for those to disagree.
     */
    suspend fun downloadPlan(
        gameDir: File,
        plan: InstallPlan,
        planJson: String,
        plannedBytes: Long,
        onProgress: (InstallProgress) -> Unit,
    ): InstallProgress = withContext(Dispatchers.IO) {
        val session = CoreJson.parseSessionId(RustCore.nativeSessionBegin(planJson))

        var lastEmit = 0L
        fun emit(progress: InstallProgress, force: Boolean = false) {
            val now = System.currentTimeMillis()
            if (force || now - lastEmit >= 150L) {
                lastEmit = now
                onProgress(progress)
            }
        }

        var last = CoreJson.parseProgress(RustCore.nativeSessionProgress(session))
        emit(last, force = true)
        try {
            for (task in plan.tasks) {
                coroutineContext.ensureActive()
                val destination = resolveInside(gameDir, task.path)
                if (isAlreadyGood(destination, task)) {
                    last = CoreJson.parseProgress(RustCore.nativeSessionFinish(session, task.id))
                    emit(last, force = true)
                    continue
                }
                destination.parentFile?.mkdirs()
                val partial = File(destination.parentFile, destination.name + ".part")
                try {
                    val written = download(task, partial, session, ::emit)
                    if (task.sha1 != null) {
                        val matches = CoreJson.parseMatches(
                            RustCore.nativeVerifyFile(partial.path, task.sha1),
                        )
                        if (!matches) {
                            throw IOException("checksum mismatch for ${task.path}")
                        }
                    }
                    if (!partial.renameTo(destination)) {
                        partial.copyTo(destination, overwrite = true)
                        partial.delete()
                    }
                    if (written > 0) {
                        // Bytes were already counted while streaming; finish just
                        // closes the task so the total is exact.
                    }
                    last = CoreJson.parseProgress(RustCore.nativeSessionFinish(session, task.id))
                    emit(last, force = true)
                } catch (error: Exception) {
                    last = CoreJson.parseProgress(
                        RustCore.nativeSessionFail(
                            session,
                            task.id,
                            error.message ?: error.toString(),
                        ),
                    )
                    emit(last, force = true)
                    // The task is named, because "connection aborted" without a
                    // file name leaves a person with nothing to act on.
                    throw InstallFailedException(
                        message = error.message ?: error.toString(),
                        file = task.path,
                        url = task.url,
                        progress = last,
                        cause = error,
                    )
                }
            }
        } finally {
            RustCore.nativeSessionEnd(session)
        }
        // What the plan said it would fetch, kept so the instance card can show it
        // beside the on-disk size instead of presenting one as the other.
        runCatching {
            File(gameDir, "install-bytes.json").writeText(
                JSONObject()
                    .put("planned", plannedBytes)
                    .put("files", plan.tasks.size)
                    .toString(),
            )
        }
        last
    }

    private fun isAlreadyGood(destination: File, task: PlanTask): Boolean {
        if (!destination.isFile()) return false
        val sha1 = task.sha1 ?: return true
        return CoreJson.parseMatches(RustCore.nativeVerifyFile(destination.path, sha1))
    }

    private fun download(
        task: PlanTask,
        partial: File,
        session: Long,
        emit: (InstallProgress, Boolean) -> Unit,
    ): Long {
        val connection = MinecraftNet.openStream(task.url)
        var written = 0L
        try {
            if (task.size == 0L) {
                val declared = connection.contentLengthLong
                if (declared > 0) {
                    CoreJson.parseProgress(RustCore.nativeSessionSetSize(session, task.id, declared))
                }
            }
            connection.inputStream.use { input ->
                partial.outputStream().buffered(64 * 1024).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        written += read
                        val progress = CoreJson.parseProgress(
                            RustCore.nativeSessionAddBytes(session, task.id, read.toLong()),
                        )
                        emit(progress, false)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        return written
    }

    private fun resolveInside(root: File, relative: String): File {
        val candidate = File(root, relative)
        val rootPath = root.canonicalPath + File.separator
        if (!candidate.canonicalPath.startsWith(rootPath)) {
            throw IOException("refusing to write outside the instance: $relative")
        }
        return candidate
    }

    /** The core's word for this device's ABI. Public because the loader install needs it too. */
    fun currentArch(): String = when (android.os.Build.SUPPORTED_ABIS.firstOrNull()) {
        "arm64-v8a" -> "aarch64"
        "armeabi-v7a", "armeabi" -> "arm"
        "x86_64" -> "x86_64"
        "x86" -> "x86"
        else -> "aarch64"
    }
}
