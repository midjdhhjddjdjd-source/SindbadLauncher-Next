package com.sindbad.launcher.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The renderer decision is a decision, not a switch: it reads the kept attempts and
 * answers which renderer the next launch starts on, and why.
 *
 * The failures these guard are the ones that make an automatic switch worse than the
 * manual setting it replaced: switching on a failure that belonged to another
 * renderer, switching to a renderer that failed the same way, or switching forever
 * between two renderers that both fail so nobody can see the real cause.
 */
class RendererPolicyTest {

    private fun attempt(
        renderer: String?,
        outcome: String? = null,
        stage: String = RendererPolicy.STARTED_STAGE,
        instance: String = "inst-1",
    ) = LaunchAttempt(
        instance = instance,
        stage = stage,
        step = "step",
        at = 0L,
        reason = null,
        renderer = renderer,
        outcome = outcome,
    )

    private val catalog = listOf("mobileglues", "ltw")

    @Test
    fun `no failures keeps the chosen renderer`() {
        val decision = RendererPolicy.decide("mobileglues", catalog, listOf(attempt("mobileglues", "DrewAFrameExitedCleanly")))
        assertEquals("mobileglues", decision.rendererId)
        assertFalse(decision.switched)
        assertEquals(RendererDecision.Reason.NONE, decision.reason)
    }

    @Test
    fun `a died before a frame record moves the launch to the next clean renderer`() {
        val decision = RendererPolicy.decide(
            "mobileglues",
            catalog,
            listOf(attempt("mobileglues", "DiedBeforeAFrame")),
        )
        assertEquals("ltw", decision.rendererId)
        assertEquals("mobileglues", decision.switchedFrom)
        assertEquals(RendererDecision.Reason.FAILED_BEFORE, decision.reason)
    }

    @Test
    fun `a record that reached the JVM and never came back counts as a failure`() {
        val decision = RendererPolicy.decide("mobileglues", catalog, listOf(attempt("mobileglues", outcome = null)))
        assertEquals("ltw", decision.rendererId)
    }

    @Test
    fun `a record that never reached the JVM is not a renderer failure`() {
        val decision = RendererPolicy.decide(
            "mobileglues",
            catalog,
            listOf(attempt("mobileglues", outcome = null, stage = "PREPARING")),
        )
        assertEquals("mobileglues", decision.rendererId)
        assertFalse(decision.switched)
    }

    @Test
    fun `a failure recorded on another renderer does not move this one`() {
        val decision = RendererPolicy.decide("ltw", catalog, listOf(attempt("mobileglues", "Crashed")))
        assertEquals("ltw", decision.rendererId)
    }

    @Test
    fun `a schema 1 record with no renderer is ignored`() {
        val decision = RendererPolicy.decide("mobileglues", catalog, listOf(attempt(renderer = null)))
        assertEquals("mobileglues", decision.rendererId)
    }

    @Test
    fun `when every renderer has failed the choice stays and says so`() {
        val decision = RendererPolicy.decide(
            "mobileglues",
            catalog,
            listOf(attempt("mobileglues", "DiedBeforeAFrame"), attempt("ltw", "DiedBeforeAFrame")),
        )
        assertEquals("mobileglues", decision.rendererId)
        assertFalse(decision.switched)
        assertEquals(RendererDecision.Reason.NO_ALTERNATIVE, decision.reason)
    }

    @Test
    fun `the alternative is the first clean one in the catalog order`() {
        val three = listOf("mobileglues", "ltw", "third")
        val decision = RendererPolicy.decide(
            "mobileglues",
            three,
            listOf(attempt("mobileglues", "Crashed"), attempt("ltw", "Crashed")),
        )
        assertEquals("third", decision.rendererId)
    }

    @Test
    fun `an empty choice is left alone`() {
        val decision = RendererPolicy.decide("", catalog, listOf(attempt("mobileglues", "Crashed")))
        assertEquals("", decision.rendererId)
        assertTrue(decision.reason == RendererDecision.Reason.NONE)
    }
}
