package com.sindbad.launcher.next.data

import com.sindbad.launcher.next.core.CoreJson
import com.sindbad.launcher.next.core.RustCore
import com.sindbad.launcher.next.core.VersionFilterKind
import com.sindbad.launcher.next.core.VersionList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fetches Mojang metadata and asks the Rust core what to show. The manifest is
 * fetched once per session; filtering and sorting happen in Rust, so changing a
 * filter costs no network at all.
 */
class VersionRepository {

    suspend fun loadManifest(): String = withContext(Dispatchers.IO) {
        MinecraftNet.fetchText(MinecraftNet.MANIFEST_URL)
    }

    fun select(manifestJson: String, kind: VersionFilterKind, query: String): VersionList =
        CoreJson.parseVersionList(
            RustCore.nativeVersionList(manifestJson, CoreJson.filterJson(kind, query)),
        )

    suspend fun fetchVersionJson(url: String): String = withContext(Dispatchers.IO) {
        MinecraftNet.fetchText(url)
    }
}
