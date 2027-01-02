package com.sindbad.launcher.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The gate between a launch and a shared report.
 *
 * A launch puts the access token in the JVM's argument array, so it can reach a
 * log line, and a report built from a launch is shared with whoever reads the bug.
 * These tests are the reason to believe the redaction code, rather than the reason
 * to believe the comment above it.
 */
class RedactionTest {

    private val token = "eyJhbGciOiJIUzI1NiJ9.a-real-looking-token-value.signature"

    @Test
    fun a_report_built_from_a_launch_with_a_token_does_not_contain_it() {
        val report = buildString {
            appendLine("Sindbad Launcher 0.1.0")
            appendLine("Args: --accessToken $token --username Moza")
            appendLine("Log tail:")
            appendLine("[12:00:01] launching with $token")
        }
        val redacted = Redaction.redact(report, listOf(token))

        assertFalse(redacted.contains(token))
        assertTrue(redacted.contains(Redaction.PLACEHOLDER))
        // the rest of the report is untouched: a redaction that eats the report
        // is as useless as one that misses the token
        assertTrue(redacted.contains("--username Moza"))
        assertTrue(redacted.contains("Sindbad Launcher 0.1.0"))
    }

    @Test
    fun the_block_form_redacts_what_the_block_builds() {
        val built = Redaction.redact(secrets = listOf(token)) {
            "token=$token"
        }
        assertEquals("token=${Redaction.PLACEHOLDER}", built)
    }

    @Test
    fun text_with_no_secrets_comes_through_unchanged() {
        val report = "Where: launch\nWhat: it failed\nDetail: no network"
        assertEquals(report, Redaction.redact(report, emptyList()))
        assertEquals(report, Redaction.redact(report, listOf(null, "")))
    }

    @Test
    fun a_short_string_is_not_treated_as_a_secret() {
        // A one-word secret would redact every occurrence of a common word in the
        // report and destroy it, which is why the floor exists.
        val report = "the game did not start"
        assertEquals(report, Redaction.redact(report, listOf("game")))
    }

    @Test
    fun every_secret_is_replaced_when_there_are_several() {
        val refresh = "M.R3_BAY.another-long-secret-value"
        val redacted = Redaction.redact(
            "access=$token refresh=$refresh",
            listOf(token, refresh),
        )
        assertFalse(redacted.contains(token))
        assertFalse(redacted.contains(refresh))
    }
}
