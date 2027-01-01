package com.movtery.zalithlauncher.path

/**
 * OURS, not 10.8.11's. An adapter.
 *
 * The borrowed window files ask for paths through this name. Our paths are owned by
 * InstanceStore and the launch plan, which is why there is almost nothing here: a borrowed
 * caller that needs a real path should be given one by the plan, not look it up.
 *
 * Keep this dumb.
 */
object PathManager {
    /**
     * 10.8.11 refreshes a cached path table here. We keep no such table: every path a
     * launch uses arrives in the plan, so there is nothing to refresh.
     */
    fun refreshPaths(vararg ignored: Any?) = Unit
}
