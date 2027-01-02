package com.sindbad.launcher.next.data

/** Which renderer this instance starts on, and why. */
data class RendererDecision(
    val rendererId: String,
    /** The renderer the instance asked for, when the decision moved away from it. */
    val switchedFrom: String? = null,
    val reason: Reason = Reason.NONE,
) {
    enum class Reason {
        /** The chosen renderer has no failure on this device. */
        NONE,

        /** It failed to draw a frame, so the launcher starts on another one. */
        FAILED_BEFORE,

        /** It failed and every other renderer has failed the same way. */
        NO_ALTERNATIVE,
    }

    val switched: Boolean get() = switchedFrom != null
}

/**
 * The renderer decision, made by the launcher instead of offered as a switch.
 *
 * 10.8.11 left this to the person: a launch that died before drawing a frame had to
 * be recognised as a renderer problem, then the setting had to be found and changed
 * by hand. The rewrite keeps the setting (the per-instance renderer row) and decides
 * on top of it, from the one piece of evidence the launcher actually holds: the kept
 * attempt records, which now carry the renderer each attempt ran on and how it ended.
 *
 * Two rules, and nothing inferred past them:
 *
 *  - a renderer that has already died before drawing a frame, or crashed, on this
 *    device is not tried again while another renderer in the core's catalog has no
 *    such record;
 *  - when every renderer in the catalog has failed the same way, the instance keeps
 *    the one it chose and says so. Rotating between two renderers that both fail
 *    would hide the real cause behind a moving setting.
 *
 * Alternatives are tried in the catalog's own order. That order is the core's, not a
 * ranking invented here. A device-based recommendation (GPU vendor, driver version)
 * is deliberately absent: 10.8.11's RendererRecommendation is not in this tree, and
 * a ranking written here would be a guess wearing a verdict's clothes.
 */
object RendererPolicy {

    /** Outcomes that mean the renderer never got as far as a frame. */
    val FAILED_OUTCOMES = setOf("Crashed", "DiedBeforeAFrame")

    /** The stage a record has reached once the JVM was handed the plan. */
    const val STARTED_STAGE = "STARTING"

    fun decide(
        chosen: String,
        catalog: List<String>,
        attempts: List<LaunchAttempt>,
    ): RendererDecision {
        if (chosen.isBlank()) return RendererDecision(chosen)
        if (failuresFor(chosen, attempts) == 0) return RendererDecision(chosen)
        val alternative = catalog.firstOrNull { id ->
            id != chosen && id.isNotBlank() && failuresFor(id, attempts) == 0
        } ?: return RendererDecision(chosen, reason = RendererDecision.Reason.NO_ALTERNATIVE)
        return RendererDecision(
            rendererId = alternative,
            switchedFrom = chosen,
            reason = RendererDecision.Reason.FAILED_BEFORE,
        )
    }

    fun failuresFor(rendererId: String, attempts: List<LaunchAttempt>): Int =
        attempts.count { it.renderer == rendererId && failed(it) }

    /**
     * A record fails the renderer when the result says the launch crashed or died
     * before a frame, or when the record reached the JVM and never came back at all.
     * The second case is the one the DIED card shows: no result was ever written, so
     * the stage in the record is the only evidence there is.
     */
    fun failed(attempt: LaunchAttempt): Boolean {
        val outcome = attempt.outcome
        if (outcome != null) return outcome in FAILED_OUTCOMES
        return attempt.stage == STARTED_STAGE
    }
}
