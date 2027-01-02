package com.sindbad.launcher.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The decision a launch makes about the account, tested where it can be:
 * without a device, a network or a Keystore.
 *
 * The case that matters most is the last one: a refresh that fails must never
 * turn into an offline launch, because that would quietly change who the player
 * is on a server.
 */
class AccountSessionTest {

    private val now = 1_000_000_000_000L
    private fun token(expiresIn: Long, refresh: String? = "refresh-token") = AccountToken(
        username = "Moza",
        uuid = "uuid-1",
        accessToken = "access-token-value",
        refreshToken = refresh,
        expiresAt = now + expiresIn,
    )

    private fun resolver(
        token: AccountToken?,
        refreshResult: (String) -> MicrosoftAuth.Result = { error("refresh should not be called") },
    ) = AccountSessionResolver(
        tokenProvider = { token },
        refresh = refreshResult,
        offlineName = "Player",
        nowMillis = { now },
    )

    @Test
    fun with_no_account_the_launch_is_offline_under_the_instance_name() {
        assertEquals(AccountSession.Offline("Player"), resolver(null).resolve())
    }

    @Test
    fun a_token_with_time_left_is_used_without_asking_microsoft() {
        val session = resolver(token(expiresIn = 60 * 60 * 1000L)).resolve()
        assertTrue(session is AccountSession.Online)
        assertEquals("Moza", (session as AccountSession.Online).username)
        assertEquals("access-token-value", session.accessToken)
    }

    @Test
    fun a_token_inside_the_five_minute_window_is_refreshed_first() {
        var asked: String? = null
        val session = resolver(token(expiresIn = 60_000L)) { refreshToken ->
            asked = refreshToken
            MicrosoftAuth.Result.SignedIn(
                AccountToken("Moza", "uuid-1", "new-token", "new-refresh", now + 86_400_000L),
            )
        }.resolve()

        assertEquals("refresh-token", asked)
        assertEquals("new-token", (session as AccountSession.Online).accessToken)
    }

    @Test
    fun a_refused_refresh_refuses_the_launch_instead_of_going_offline() {
        val session = resolver(token(expiresIn = 60_000L)) {
            MicrosoftAuth.Result.Expired("the session expired")
        }.resolve()

        assertEquals(AccountSession.Refused(RefuseReason.SessionExpired), session)
        // the sentence that matters: it is a refusal, not an offline launch
        assertTrue(session !is AccountSession.Offline)
    }

    @Test
    fun a_network_failure_while_refreshing_is_not_a_dead_session() {
        val session = resolver(token(expiresIn = 60_000L)) {
            MicrosoftAuth.Result.Refused(MicrosoftAuth.Reason.Network, "no route to host")
        }.resolve()

        assertEquals(AccountSession.Refused(RefuseReason.RefreshUnavailable), session)
    }

    @Test
    fun a_token_with_no_refresh_token_and_no_time_left_is_a_sign_in() {
        val session = resolver(token(expiresIn = 1_000L, refresh = null)).resolve()
        assertEquals(AccountSession.Refused(RefuseReason.SessionExpired), session)
    }
}
