package com.sindbad.launcher.next.data

import org.json.JSONObject

/**
 * Which folder under `versions/` an instance is on.
 *
 * One rule, in one place, because it is read by three call sites that must agree: the
 * launch plan (which reads `versions/<dir>/<dir>.json`), the client-jar lookup (which
 * reads `versions/<dir>/<dir>.jar`), and a loader install, which moves the instance onto
 * a new folder and writes the name into the config. When they disagreed, a launch
 * refused with "not installed" for a version that was installed, and nothing in the app
 * said why.
 *
 * The folder is a field, not the instance id: a rename moves both, and reading the id
 * here would look for a folder the install moved away. A config written before the field
 * existed has no value, so the instance id is the fallback and is what those instances
 * really use.
 */
object InstanceVersionDir {

    const val KEY = "versionDirName"

    fun of(config: JSONObject?, instanceId: String): String =
        config?.optString(KEY)?.takeIf { it.isNotBlank() } ?: instanceId

    /** `versions/<dir>/<dir>.json`: the version json the launch plan reads. */
    fun versionJson(gameDir: java.io.File, dir: String) =
        java.io.File(java.io.File(gameDir, "versions/$dir"), "$dir.json")
}
