package com.sindbad.launcher.next.data

import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Getting a loader's version json, which the loaders deliver differently.
 *
 * Fabric and Quilt serve it as JSON for a game version and a loader build.
 * NeoForge does not: its maven directory holds `neoforge-<version>-installer.jar`
 * and the profile is `version.json` inside that jar. The merge path is the same
 * either way, which is why the difference lives here as a property of the loader
 * ([ProfileSource]) rather than as a second install path.
 *
 * An installer jar is a stranger's file, so two rules are in the code rather than
 * in a comment:
 *
 * - Only `version.json` is read. Nothing is extracted to disk, no other entry is
 *   opened, and the jar is never executed or unpacked.
 * - The entry is capped before it is read. A zip entry can claim any size, so an
 *   entry over [MAX_ENTRY_BYTES] is refused as an invalid profile rather than
 *   being allowed to exhaust a phone's memory.
 */
sealed interface LoaderProfile {

    data class Ready(val json: String) : LoaderProfile

    /** The profile could not be fetched at all: the connection or the service. */
    data class Unreachable(val detail: String) : LoaderProfile

    /** The profile was there and was not usable. */
    data class Invalid(val detail: String) : LoaderProfile

    companion object {

        /** Two megabytes. Fabric's profile for 26.4.1 is about 12 KB, NeoForge's too. */
        const val MAX_ENTRY_BYTES = 2 * 1024 * 1024

        const val PROFILE_ENTRY = "version.json"

        /** NeoForge's installer, which is the only place its profile is published. */
        fun neoforgeInstallerUrl(loaderVersion: String): String =
            "https://maven.neoforged.net/releases/net/neoforged/neoforge/$loaderVersion/" +
                "neoforge-$loaderVersion-installer.jar"

        /**
         * The profile for one loader build.
         *
         * [fetchText] and [fetchBytes] are injected so this is testable without a
         * network and so a device and a test take the same path.
         */
        fun fetch(
            loader: ModLoader,
            gameVersion: String,
            loaderVersion: String,
            fetchText: (String) -> String,
            fetchBytes: (String) -> ByteArray,
        ): LoaderProfile = when (loader.profileSource) {
            ProfileSource.Remote -> {
                val url = LoaderCatalog.profileUrl(loader, gameVersion, loaderVersion)
                    ?: return Invalid("no profile address for ${loader.id} $loaderVersion")
                runCatching { fetchText(url) }
                    .map { text ->
                        if (text.isBlank()) Invalid("the profile for $loaderVersion was empty") else Ready(text)
                    }
                    .getOrElse { Unreachable(it.message.orEmpty()) }
            }

            ProfileSource.InstallerJar -> {
                val installer = neoforgeInstallerUrl(loaderVersion)
                val bytes = runCatching { fetchBytes(installer) }
                    .getOrElse { return Unreachable(it.message.orEmpty()) }
                readEntry(bytes.inputStream(), PROFILE_ENTRY)
            }
        }

        /**
         * Reads one named entry from a zip stream and nothing else.
         *
         * Missing or oversized is [Invalid], and reading stops at the cap rather
         * than trusting the size the entry claims.
         */
        fun readEntry(
            stream: InputStream,
            name: String,
            maxBytes: Int = MAX_ENTRY_BYTES,
        ): LoaderProfile = runCatching {
            ZipInputStream(stream.buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory && entry.name == name) {
                        if (entry.size > maxBytes) {
                            return@use Invalid("$name claims ${entry.size} bytes, over the $maxBytes cap")
                        }
                        // Read at most maxBytes + 1, so a header that lies about
                        // its size cannot run past the cap either.
                        val buffer = ByteArray(maxBytes + 1)
                        var filled = 0
                        while (filled < buffer.size) {
                            val read = zip.read(buffer, filled, buffer.size - filled)
                            if (read <= 0) break
                            filled += read
                        }
                        if (filled > maxBytes) {
                            return@use Invalid("$name is over the $maxBytes cap")
                        }
                        return@use Ready(String(buffer, 0, filled, Charsets.UTF_8))
                    }
                    entry = zip.nextEntry
                }
                Invalid("$name is not in the installer")
            }
        }.getOrElse { Invalid(it.message ?: it.toString()) }
    }
}
