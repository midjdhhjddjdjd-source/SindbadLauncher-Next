package com.sindbad.launcher.next.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * The attempt record, which is the only evidence of a launch that took the app
 * down with it.
 *
 * A launch runs the JVM in this process, so when the JVM ends the process ends.
 * The record on disk is what a person sees on the next start, and what the
 * diagnostic report carries. Every case here is one where that evidence could
 * quietly be wrong: the previous attempt overwritten, the kept history growing
 * forever, one corrupt file taking out the whole screen, or a JSON null turning
 * into four characters that get shared with somebody.
 */
class AttemptLogTest {

    private lateinit var root: File
    private lateinit var log: AttemptLog

    @Before
    fun setUp() {
        root = File(System.getProperty("java.io.tmpdir"), "attempt-log-${System.nanoTime()}")
        root.mkdirs()
        log = AttemptLog(root)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun `a new attempt keeps the one before it`() {
        log.begin("survival", "preparing")
        log.record("survival", "STARTING", "handing over to the engine", at = 1_000L)
        log.begin("creative", "preparing")

        assertEquals("the live record is the new attempt", "creative", log.read()?.instance)
        val kept = log.history()
        assertEquals(1, kept.size)
        assertEquals("survival", kept[0].instance)
        assertEquals("the stage it had reached survives", "STARTING", kept[0].stage)
        assertEquals("handing over to the engine", kept[0].step)
    }

    @Test
    fun `a cleared attempt is kept, not erased`() {
        log.begin("survival", "preparing")
        log.record("survival", "RUNNING", "the game is running", at = 2_000L)
        log.clear()

        assertNull("nothing is owed once the attempt came back", log.read())
        assertEquals(1, log.history().size)
        assertEquals("RUNNING", log.history()[0].stage)
    }

    @Test
    fun `the history keeps five and drops the oldest`() {
        repeat(7) { index ->
            log.begin("attempt$index", "preparing")
            log.record("attempt$index", "RUNNING", "step $index", at = 1_000L * (index + 1))
        }
        // The seventh is live, the six before it were archived, and one of those
        // six had to go.
        assertEquals(5, log.history(limit = 100).size)
        assertEquals("attempt6", log.read()?.instance)
        val kept = log.history(limit = 100).map { it.instance }
        assertFalse("the oldest attempt was dropped", kept.contains("attempt0"))
        assertTrue("the newest kept attempt is here", kept.contains("attempt5"))
    }

    @Test
    fun `the history is newest first`() {
        // Three attempts in the order they happened, then the newest one still
        // live: the history holds what came before it, newest of those first.
        listOf(3_000L, 1_000L, 2_000L, 4_000L).forEach { at ->
            log.begin("at$at", "preparing")
            log.record("at$at", null, "step", at = at)
        }
        assertEquals(listOf("at3000", "at2000", "at1000"), log.history().map { it.instance })
        assertEquals("at4000", log.read()?.instance)
    }

    @Test
    fun `one corrupt file does not take the history with it`() {
        log.begin("good", "preparing")
        log.record("good", "RUNNING", "the game is running", at = 5_000L)
        log.clear()
        File(root, "attempts/attempt-9000.json").writeText("{ this is not json")

        val kept = log.history()
        assertEquals("the readable attempt is still there", 1, kept.size)
        assertEquals("good", kept[0].instance)
    }

    @Test
    fun `a missing reason reads as nothing, not as the word null`() {
        log.begin("survival", "preparing")
        assertNull("a record with no reason has no reason", log.read()?.reason)
        assertFalse(
            "the four characters never reach a shared report",
            log.live.readText().contains("\"reason\":\"null\""),
        )
    }

    @Test
    fun `a record written by another version is read for what it says`() {
        // Nothing in the reader requires a schema it knows: an older or newer
        // record still names the instance and the stage, and that is what the
        // screen has to show. Refusing it would mean a person sees nothing at all.
        File(root, "last-attempt.json").writeText(
            """{"schema":99,"instance":"survival","stage":"DIED","step":"the game stopped","at":7000}""",
        )
        assertEquals("DIED", log.read()?.stage)
        assertEquals(7_000L, log.read()?.at)
    }

    @Test
    fun `the renderer survives the stages that follow it`() {
        // The renderer is written once, at begin, and every stage rewrites the file.
        // Before this was handled, the second stage erased it and the renderer
        // decision read records with no renderer in them, which look like schema 1
        // records and are ignored.
        log.begin("survival", "preparing", renderer = "mobileglues")
        log.record("survival", "STARTING", "handing over to the engine", at = 1_000L)
        assertEquals("mobileglues", log.read()?.renderer)
        log.finish("DiedBeforeAFrame")
        assertEquals("mobileglues", log.history().firstOrNull()?.renderer)
    }

    @Test
    fun `finish keeps the outcome with the record it belongs to`() {
        log.begin("survival", "preparing", renderer = "ltw")
        log.record("survival", "STARTING", "handing over to the engine", at = 1_000L)
        log.finish("DiedBeforeAFrame")
        assertNull("the live slot is empty after a result", log.read())
        val kept = log.history().firstOrNull()
        assertEquals("DiedBeforeAFrame", kept?.outcome)
        assertEquals("survival", kept?.instance)
    }

    @Test
    fun `finish without a result keeps the record without an outcome`() {
        // A child that never wrote a result still leaves an attempt behind, and that
        // attempt is the evidence the DIED card shows. Finishing it must not invent
        // an outcome for it.
        log.begin("survival", "preparing", renderer = "ltw")
        log.record("survival", "STARTING", "handing over to the engine", at = 1_000L)
        log.finish(null)
        assertNull(log.history().firstOrNull()?.outcome)
    }

    @Test
    fun `an empty file is not an attempt`() {
        File(root, "last-attempt.json").writeText("")
        assertNull(log.read())
        assertEquals(0, log.history().size)
    }
}
