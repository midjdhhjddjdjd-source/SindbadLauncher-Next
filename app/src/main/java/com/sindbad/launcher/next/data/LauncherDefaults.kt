package com.sindbad.launcher.next.data

/**
 * The values an instance inherits when it has none of its own.
 *
 * Three of them, and they are the three a person sets once and does not want to set
 * again on every new instance: RAM, renderer, and render scale. The rule is one
 * sentence long and it is the whole class: the instance wins, the launcher default
 * comes second, and the built-in value is last.
 *
 * A blank or zero value counts as absent at every level. A stored 0 for the render
 * scale already means "follow the launcher" to the core, and a blank renderer id
 * means the config predates the field, so treating either as a choice would make
 * "unset" behave differently depending on which screen wrote it.
 */
data class LauncherDefaults(
    val ramMb: Int? = null,
    val renderer: String? = null,
    val resolutionRatio: Int? = null,
) {
    companion object {

        /** Used when neither the instance nor the launcher says anything. */
        const val DEFAULT_RENDERER = "ltw"

        const val DEFAULT_RATIO = 100

        fun rendererFor(instance: String?, launcher: LauncherDefaults): String =
            instance?.takeIf { it.isNotBlank() }
                ?: launcher.renderer?.takeIf { it.isNotBlank() }
                ?: DEFAULT_RENDERER

        fun ratioFor(instance: Int?, launcher: LauncherDefaults): Int =
            instance?.takeIf { it > 0 }
                ?: launcher.resolutionRatio?.takeIf { it > 0 }
                ?: DEFAULT_RATIO

        /**
         * RAM has a third level the other two do not: a device figure from the core,
         * which is what a fresh install picks. It comes after the launcher default
         * and before nothing, and null means the core decides.
         */
        fun ramFor(instance: Int?, launcher: LauncherDefaults, deviceRamMb: Int?): Int? =
            instance?.takeIf { it > 0 }
                ?: launcher.ramMb?.takeIf { it > 0 }
                ?: deviceRamMb
    }
}
