package com.sindbad.launcher.next.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * The mod loaders this build can offer, and how each one publishes its builds.
 *
 * Forge is not here on purpose: Fabric, Quilt and NeoForge publish a profile for
 * every game version, while Forge ships an installer jar that has to be run. That
 * is a different job, and a picker that offered it would be offering something
 * this build cannot do.
 */
enum class ModLoader(val id: String, val profileSource: ProfileSource) {
    Fabric("fabric", ProfileSource.Remote),
    Quilt("quilt", ProfileSource.Remote),
    NeoForge("neoforge", ProfileSource.InstallerJar),
}

/**
 * Where a loader publishes its version json.
 *
 * This is a property of the loader rather than a URL field with a null in it, so
 * that a loader which delivers its profile differently drops in without a second
 * code path: the picker asks each loader where its profile comes from and fetches
 * it the way that loader says.
 */
enum class ProfileSource {
    /** Served as JSON for a game version and a loader build. */
    Remote,

    /** Inside the installer jar, as `version.json`, and nowhere else. */
    InstallerJar,
}

/** One build of a loader, as the loader's own list describes it. */
data class LoaderBuild(
    val version: String,
    /** False for a beta or alpha: still installable, but it says so. */
    val stable: Boolean,
)

/** What asking a loader for its builds came back with. */
sealed interface LoaderList {
    data class Ready(val builds: List<LoaderBuild>) : LoaderList

    /** The loader exists, but has nothing for this game version. */
    data object NoBuildForThisVersion : LoaderList

    /** The list could not be fetched at all: the connection or the service. */
    data class Unreachable(val detail: String) : LoaderList
}

/**
 * The four ways a loader install stops, each one a person stuck in a different
 * place. They are named here rather than as one "install failed", because the
 * thing a screen can usefully do is say which of the four it is.
 */
enum class LoaderFailure {
    /** The base version is not installed, so the loader has nothing to build on. */
    ParentNotInstalled,

    /**
     * The loader has no build for this game version. This one is the picker's own
     * fact and never comes from the core: the core is never asked to install a
     * build that does not exist.
     */
    NoBuildForThisVersion,

    /** The profile did not parse, or names no main class of its own. */
    ProfileInvalid,

    /** A library the profile names has no download address. */
    LibraryWithoutUrl,

    /** The profile's main class is not on the classpath after the merge. */
    MissingMainClass,

    /** The version json could not be written, so the instance is unchanged. */
    WriteFailed,
}

/**
 * Where each loader publishes its builds, and how to read the answer.
 *
 * The three services answer differently and the differences are not cosmetic:
 * Fabric answers a game version it does not know with HTTP 400 and an empty
 * array, Quilt answers HTTP 404 with a JSON error, and NeoForge publishes one
 * flat list of every build it has ever made and numbers each build by the game
 * version it is for. A parser that treated those three the same way would show an
 * empty screen where it should say "no build for this version", or the opposite.
 */
object LoaderCatalog {

    const val NEOFORGE_VERSIONS =
        "https://maven.neoforged.net/api/maven/versions/releases/net/neoforged/neoforge"

    fun url(loader: ModLoader, gameVersion: String): String = when (loader) {
        ModLoader.Fabric -> "https://meta.fabricmc.net/v2/versions/loader/$gameVersion"
        ModLoader.Quilt -> "https://meta.quiltmc.org/v3/versions/loader/$gameVersion"
        ModLoader.NeoForge -> NEOFORGE_VERSIONS
    }

    /**
     * Where a loader's own version json lives, for the builds the picker lists.
     *
     * Fabric and Quilt serve it as JSON per game version and per loader build. The
     * profile's own id is `fabric-loader-<loaderVersion>-<gameVersion>`, the same
     * id the core names, and that is the point: the app never derives it.
     *
     * NeoForge returns null, and the null is the finding: it publishes no profile
     * JSON at its maven path, only `neoforge-<version>-installer.jar`, and the
     * profile is `version.json` inside that jar. Reading it means unpacking the
     * jar, which is a decision rather than a detail.
     */
    fun profileUrl(loader: ModLoader, gameVersion: String, loaderVersion: String): String? =
        when (loader.profileSource) {
            ProfileSource.Remote -> when (loader) {
                ModLoader.Fabric ->
                    "https://meta.fabricmc.net/v2/versions/loader/$gameVersion/$loaderVersion/profile/json"
                ModLoader.Quilt ->
                    "https://meta.quiltmc.org/v3/versions/loader/$gameVersion/$loaderVersion/profile/json"
                ModLoader.NeoForge -> null
            }
            // The installer is a jar, not a profile: what it is fetched for is
            // decided by LoaderProfile, and it is not a URL that returns json.
            ProfileSource.InstallerJar -> null
        }

    fun parse(loader: ModLoader, gameVersion: String, status: Int, body: String): LoaderList =
        when (loader) {
            ModLoader.Fabric -> parseFabric(status, body)
            ModLoader.Quilt -> parseQuilt(status, body)
            ModLoader.NeoForge -> parseNeoForge(gameVersion, status, body)
        }

    private fun parseFabric(status: Int, body: String): LoaderList {
        // The status is not the answer: Fabric answers 400 for a game version it
        // has no build for, and the body is an empty array. The array decides.
        val rows = runCatching { JSONArray(body) }.getOrNull()
            ?: return LoaderList.Unreachable("HTTP $status")
        val builds = ArrayList<LoaderBuild>(rows.length())
        for (index in 0 until rows.length()) {
            val loader = rows.optJSONObject(index)?.optJSONObject("loader") ?: continue
            val version = loader.optString("version")
            if (version.isBlank()) continue
            builds += LoaderBuild(version, loader.optBoolean("stable", true))
        }
        return finish(builds)
    }

    private fun parseQuilt(status: Int, body: String): LoaderList {
        val rows = runCatching { JSONArray(body) }.getOrNull()
        if (rows == null) {
            // Quilt answers 404 with {"code":"not_found"} for a game version it
            // does not know, which means the same thing here as no build: the
            // loader has nothing for this version.
            val error = runCatching { JSONObject(body) }.getOrNull()
            if (status == 404 && error?.optString("code") == "not_found") {
                return LoaderList.NoBuildForThisVersion
            }
            return LoaderList.Unreachable("HTTP $status")
        }
        val builds = ArrayList<LoaderBuild>(rows.length())
        for (index in 0 until rows.length()) {
            val loader = rows.optJSONObject(index)?.optJSONObject("loader") ?: continue
            val version = loader.optString("version")
            if (version.isBlank()) continue
            // Quilt does not carry a stable flag: it marks a pre-release in the
            // version string itself, which is the only signal there is.
            builds += LoaderBuild(version, stable = !version.contains('-'))
        }
        return finish(builds)
    }

    private fun parseNeoForge(gameVersion: String, status: Int, body: String): LoaderList {
        val versions = runCatching { JSONObject(body).getJSONArray("versions") }.getOrNull()
            ?: return LoaderList.Unreachable("HTTP $status")
        val prefix = prefixFor(gameVersion)
        val builds = ArrayList<LoaderBuild>()
        for (index in 0 until versions.length()) {
            val version = versions.optString(index)
            if (!version.startsWith(prefix)) continue
            builds += LoaderBuild(version, stable = !version.contains('-'))
        }
        return finish(builds)
    }

    /**
     * NeoForge numbers a build by the game version it is for: 1.21.11 gets 21.11.x
     * (the leading 1 is dropped) and 26.4.1 gets 26.4.1.x. The dot at the end
     * matters: 21.1. must not match 21.10.5.
     */
    internal fun prefixFor(gameVersion: String): String =
        if (gameVersion.startsWith("1.")) gameVersion.removePrefix("1.") + "." else "$gameVersion."

    private fun finish(builds: List<LoaderBuild>): LoaderList {
        if (builds.isEmpty()) return LoaderList.NoBuildForThisVersion
        // Sorted here rather than trusted: Quilt's list for one game version is
        // not in version order (beta.9 arrives before beta.7), and a picker whose
        // newest build is in the middle is a picker people scroll to the bottom of.
        return LoaderList.Ready(builds.sortedWith(Comparator { a, b -> compareVersions(b.version, a.version) }))
    }

    /** Newest first. Numeric where both segments are numbers, so beta.10 is after beta.9. */
    internal fun compareVersions(a: String, b: String): Int {
        val (aMain, aPre) = splitVersion(a)
        val (bMain, bPre) = splitVersion(b)
        val main = compareSegments(aMain, bMain)
        if (main != 0) return main
        return when {
            aPre == null && bPre == null -> 0
            // A release is newer than a pre-release with the same numbers.
            aPre == null -> 1
            bPre == null -> -1
            else -> compareSegments(aPre, bPre)
        }
    }

    private fun splitVersion(version: String): Pair<List<String>, List<String>?> {
        val core = version.substringBefore('+')
        val main = core.substringBefore('-')
        val pre = core.substringAfter('-', "").takeIf { it.isNotEmpty() }?.split('.')
        return main.split('.') to pre
    }

    private fun compareSegments(a: List<String>, b: List<String>): Int {
        for (index in 0 until maxOf(a.size, b.size)) {
            val left = a.getOrNull(index) ?: return -1
            val right = b.getOrNull(index) ?: return 1
            val leftNumber = left.toIntOrNull()
            val rightNumber = right.toIntOrNull()
            val step = if (leftNumber != null && rightNumber != null) {
                leftNumber.compareTo(rightNumber)
            } else {
                left.compareTo(right)
            }
            if (step != 0) return step
        }
        return 0
    }
}
