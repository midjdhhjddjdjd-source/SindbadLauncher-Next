package com.sindbad.launcher.next.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Who the plan is told is playing.
 *
 * The defect these guard against is the quiet one: a signed-in launch that still
 * says its token is substituted. That launch does not fail, it plays as somebody
 * else, and on a server that is the worst thing this launcher can do. The other
 * half is the token itself: it goes into the plan, and nowhere else.
 */
class AccountFieldsTest {

    @Test
    fun `a signed-in session sends its own name, uuid and token`() {
        val fields = AccountFields.of(
            AccountSession.Online(username = "Moza", uuid = "069a79f4-uuid", accessToken = "mc-token"),
        )
        assertEquals("Moza", fields?.username)
        assertEquals("069a79f4-uuid", fields?.uuid)
        assertEquals("mc-token", fields?.accessToken)
        assertFalse("the token is real, so it is not substituted", fields!!.tokenSubstituted)
        assertFalse("this is not an offline launch", fields.offlineLogin)
    }

    @Test
    fun `an offline session sends the instance name and the zero uuid`() {
        val fields = AccountFields.of(AccountSession.Offline("Ahmed"))
        assertEquals("Ahmed", fields?.username)
        assertEquals(AccountFields.OFFLINE_UUID, fields?.uuid)
        assertNull("an offline launch has no token to send", fields?.accessToken)
        assertTrue(fields!!.tokenSubstituted)
        assertTrue(fields.offlineLogin)
    }

    @Test
    fun `a signed-in session never carries the offline uuid`() {
        val online = AccountFields.of(AccountSession.Online("Moza", "real-uuid", "token"))
        assertTrue(online!!.uuid != AccountFields.OFFLINE_UUID)
    }

    @Test
    fun `a refused session has no fields at all`() {
        // Not a fallback and not an offline launch: nothing is sent, because no
        // plan should be built for a session that cannot be made usable.
        assertNull(AccountFields.of(AccountSession.Refused(RefuseReason.SessionExpired)))
        assertNull(AccountFields.of(AccountSession.Refused(RefuseReason.RefreshUnavailable)))
    }
}
