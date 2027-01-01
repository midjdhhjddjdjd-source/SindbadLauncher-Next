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

    private companion object {
        const val KEY_CURRENT = "current_instance"
    }
}
