package com.sindbad.launcher.next.data

import android.content.Context

/**
 * The little the launcher remembers between runs that is not an instance's own
 * config: which install the Play button means.
 *
 * It is deliberately one value and not a settings screen's worth. Anything a
 * person chooses about an instance belongs in that instance's config; this is
 * only the choice of which instance is in front.
 */
class Preferences(context: Context) {

    private val prefs = context.getSharedPreferences("sindbad", Context.MODE_PRIVATE)

    /** The id of the install Play should start, or null when nobody has chosen. */
    var currentInstance: String?
        get() = prefs.getString(KEY_CURRENT, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().apply {
                if (value.isNullOrBlank()) remove(KEY_CURRENT) else putString(KEY_CURRENT, value)
            }.apply()
        }

    /**
     * The launcher-wide defaults an instance inherits: RAM, renderer and render
     * scale. Null means nobody has chosen, which is different from choosing zero.
     */
    var launcherRamMb: Int?
        get() = prefs.getInt(KEY_RAM, 0).takeIf { it > 0 }
        set(value) {
            prefs.edit().apply {
                if (value == null || value <= 0) remove(KEY_RAM) else putInt(KEY_RAM, value)
            }.apply()
        }

    var launcherRenderer: String?
        get() = prefs.getString(KEY_RENDERER, null)?.takeIf { it.isNotBlank() }
        set(value) {
            prefs.edit().apply {
                if (value.isNullOrBlank()) remove(KEY_RENDERER) else putString(KEY_RENDERER, value)
            }.apply()
        }

    var launcherResolutionRatio: Int?
        get() = prefs.getInt(KEY_RATIO, 0).takeIf { it > 0 }
        set(value) {
            prefs.edit().apply {
                if (value == null || value <= 0) remove(KEY_RATIO) else putInt(KEY_RATIO, value)
            }.apply()
        }

    /** All three at once, for the one place that reads them to build a plan. */
    fun launcherDefaults(): LauncherDefaults = LauncherDefaults(
        ramMb = launcherRamMb,
        renderer = launcherRenderer,
        resolutionRatio = launcherResolutionRatio,
    )

    private companion object {
        const val KEY_CURRENT = "current_instance"
        const val KEY_RAM = "launcher_ram_mb"
        const val KEY_RENDERER = "launcher_renderer"
        const val KEY_RATIO = "launcher_resolution_ratio"
    }
}
