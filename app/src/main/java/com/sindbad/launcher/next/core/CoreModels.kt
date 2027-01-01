package com.sindbad.launcher.next.core

import org.json.JSONArray
import org.json.JSONObject

/** Thrown when the core answers `{"ok": false}`. The message is the core's own. */
class CoreException(message: String) : Exception(message)

enum class VersionFilterKind { All, Releases, Snapshots }

data class VersionRow(
    val id: String,
    val kind: String,
    val releaseTime: String,
    val url: String,
)

data class VersionList(
    val latestRelease: String,
    val latestSnapshot: String,
    val versions: List<VersionRow>,
)

data class PlanTask(
    val id: String,
    val url: String,
    val path: String,
    val sha1: String?,
    val size: Long,
)

data class InstallPlan(
    val totalBytes: Long,
    val tasks: List<PlanTask>,
)

data class InstallProgress(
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

/** One installed Java runtime, as Rust's discovery reports it. */
data class RuntimeRow(
    val id: String,
    val javaMajor: Int,
    val javaHome: String,
    val jdk8: Boolean,
    val installedAt: String?,
    /** Natives for another architecture that a launch never loads. */
    val warnings: List<String> = emptyList(),
)

/** What the plan screen shows: the decision Rust reached, not a guess. */
data class PlanPreview(
    val runtimeName: String,
    val javaHome: String,
    val isJdk8: Boolean,
    val renderWidth: Int,
    val renderHeight: Int,
    val dlopenCount: Int,
    val engineLibraryCount: Int,
    val argCount: Int,
    val valid: Boolean,
    val schemaVersion: Int,
    val rendererId: String,
    val classpathCount: Int,
    val cwd: String,
    val logPath: String,
    val markerDir: String,
)

/** One renderer the build knows, with the graphics values it can present. */
data class RendererOption(
    val id: String,
    val name: String,
    val graphicsApis: List<String>,
)

data class InstanceRow(
    val id: String,
    val name: String,
    val versionId: String,
    val ramMb: Int,
    val sizeBytes: Long,
    /** Null until the instance has been launched once. The list orders on it. */
    val lastPlayedAt: String? = null,
)

object CoreJson {

    private fun JSONObject.requireOk(): JSONObject {
        if (!optBoolean("ok", false)) {
            throw CoreException(optString("error", "unknown core error"))
        }
        return this
    }

    fun parseVersionList(json: String): VersionList {
        val root = JSONObject(json).requireOk()
        val rows = root.optJSONArray("versions") ?: JSONArray()
        val versions = ArrayList<VersionRow>(rows.length())
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            versions += VersionRow(
                id = row.getString("id"),
                kind = row.optString("kind", "release"),
                releaseTime = row.optString("releaseTime", ""),
                url = row.getString("url"),
            )
        }
        return VersionList(
            latestRelease = root.optString("latestRelease", ""),
            latestSnapshot = root.optString("latestSnapshot", ""),
            versions = versions,
        )
    }

    fun parseInstallPlan(json: String): InstallPlan {
        val root = JSONObject(json).requireOk()
        val plan = root.getJSONObject("plan")
        val rows = plan.optJSONArray("tasks") ?: JSONArray()
        val tasks = ArrayList<PlanTask>(rows.length())
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            tasks += PlanTask(
                id = row.getString("id"),
                url = row.getString("url"),
                path = row.getString("path"),
                sha1 = if (row.isNull("sha1")) null else row.optString("sha1"),
                size = row.optLong("size", 0L),
            )
        }
        return InstallPlan(totalBytes = plan.optLong("totalBytes", 0L), tasks = tasks)
    }

    fun parseSessionId(json: String): Long = JSONObject(json).requireOk().getLong("session")

    fun parseProgress(json: String): InstallProgress {
        val root = JSONObject(json).requireOk()
        val progress = root.getJSONObject("progress")
        return InstallProgress(
            bytesDone = progress.optLong("bytesDone", 0L),
            bytesTotal = progress.optLong("bytesTotal", 0L),
            percentBp = progress.optInt("percentBp", 0),
            tasksDone = progress.optInt("tasksDone", 0),
            tasksTotal = progress.optInt("tasksTotal", 0),
            tasksFailed = progress.optInt("tasksFailed", 0),
            current = if (progress.isNull("current")) null else progress.optString("current"),
            finished = progress.optBoolean("finished", false),
        )
    }

    fun parseInstances(json: String): List<InstanceRow> {
        val root = JSONObject(json).requireOk()
        val rows = root.optJSONArray("instances") ?: JSONArray()
        val instances = ArrayList<InstanceRow>(rows.length())
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            instances += InstanceRow(
                id = row.getString("id"),
                name = row.optString("name", row.getString("id")),
                versionId = row.optString("versionId", ""),
                ramMb = row.optInt("ramMb", 0),
                sizeBytes = row.optLong("sizeBytes", 0L),
                lastPlayedAt = if (row.isNull("lastPlayedAt")) {
                    null
                } else {
                    row.optString("lastPlayedAt").takeIf { it.isNotBlank() }
                },
            )
        }
        return instances
    }

    fun parseCreatedInstance(json: String): InstanceRow {
        val root = JSONObject(json).requireOk()
        val row = root.getJSONObject("instance")
        return InstanceRow(
            id = row.getString("id"),
            name = row.optString("name", row.getString("id")),
            versionId = row.optString("versionId", ""),
            ramMb = row.optInt("ramMb", 0),
            sizeBytes = 0L,
        )
    }

    /** One instance's stored config, kept as json so editing it keeps every field. */
    fun parseInstanceConfig(json: String): JSONObject =
        JSONObject(json).requireOk().getJSONObject("instance")

    fun parseRenderers(json: String): List<RendererOption> {
        val root = JSONObject(json).requireOk()
        val rows = root.optJSONArray("renderers") ?: JSONArray()
        val renderers = ArrayList<RendererOption>(rows.length())
        for (index in 0 until rows.length()) {
            val row = rows.getJSONObject(index)
            val apis = row.optJSONArray("graphicsApis") ?: JSONArray()
            val values = ArrayList<String>(apis.length())
            for (api in 0 until apis.length()) values += apis.getString(api)
            renderers += RendererOption(
                id = row.getString("id"),
                name = row.optString("name", row.getString("id")),
                graphicsApis = values,
            )
        }
        return renderers
    }

    /** What applying the graphics switch did, as the core named it. */
    fun parseGraphicsOutcome(json: String): String {
        val root = JSONObject(json).requireOk()
        return root.optString("outcome", "")
    }

    /** For calls that only report success or failure, like delete. */
    fun checkOk(json: String) {
        JSONObject(json).requireOk()
    }

    fun parseSize(json: String): Pair<Long, String> {
        val root = JSONObject(json).requireOk()
        return root.optLong("bytes", 0L) to root.optString("label", "")
    }

    fun parseMatches(json: String): Boolean = JSONObject(json).requireOk().optBoolean("matches", false)

    /** The target JSON out of a `launch_target` reply, ready to hand back to Rust. */
    fun parseTarget(json: String): String = JSONObject(json).requireOk().getJSONObject("target").toString()

    /** The plan object out of a plan reply, which is what the executor parses. */
    fun planJson(json: String): String =
        JSONObject(json).requireOk().getJSONObject("plan").toString()

    fun parseRuntimes(json: String): List<RuntimeRow> {
        val array = JSONObject(json).requireOk().optJSONArray("runtimes") ?: return emptyList()
        return (0 until array.length()).map { index ->
            val row = array.getJSONObject(index)
            RuntimeRow(
                id = row.optString("id", ""),
                javaMajor = row.optInt("javaMajor", 0),
                javaHome = row.optString("javaHome", ""),
                jdk8 = row.optBoolean("jdk8", false),
                installedAt = row.optString("installedAt", "").ifBlank { null },
                warnings = row.optJSONArray("warnings")?.let { array ->
                    (0 until array.length()).map { array.optString(it) }.filter { it.isNotBlank() }
                } ?: emptyList(),
            )
        }
    }

    fun parsePlan(json: String): PlanPreview {
        val root = JSONObject(json).requireOk()
        val plan = root.getJSONObject("plan")
        val java = plan.getJSONObject("java")
        val derived = plan.getJSONObject("derived")
        val exec = plan.getJSONObject("exec")
        return PlanPreview(
            runtimeName = java.optString("runtime_name", ""),
            javaHome = java.optString("home", ""),
            isJdk8 = java.optBoolean("is_jdk8", false),
            renderWidth = derived.optInt("render_width", 0),
            renderHeight = derived.optInt("render_height", 0),
            dlopenCount = java.optJSONArray("dlopen_libraries")?.length() ?: 0,
            engineLibraryCount = exec.optJSONArray("engine_libraries")?.length() ?: 0,
            argCount = exec.optJSONArray("args")?.length() ?: 0,
            valid = root.optBoolean("valid", false),
            schemaVersion = plan.optInt("schema_version", 0),
            rendererId = plan.optJSONObject("renderer")?.optString("id", "").orEmpty(),
            classpathCount = java.optJSONArray("classpath")?.length() ?: 0,
            cwd = exec.optString("cwd", ""),
            logPath = exec.optString("log_path", ""),
            markerDir = exec.optString("marker_dir", ""),
        )
    }

    fun filterJson(kind: VersionFilterKind, query: String): String {
        val kinds = when (kind) {
            VersionFilterKind.All -> JSONArray()
            VersionFilterKind.Releases -> JSONArray().put("release")
            VersionFilterKind.Snapshots -> JSONArray().put("snapshot")
        }
        return JSONObject()
            .put("kinds", kinds)
            .put("query", query.trim())
            .toString()
    }
}
