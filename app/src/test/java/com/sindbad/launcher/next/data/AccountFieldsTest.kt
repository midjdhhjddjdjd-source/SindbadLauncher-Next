package com.sindbad.launcher.next.data

import org.json.JSONObject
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

    @Test
    fun `the plan is given the token under the name serde reads`() {
        // The wire name is the whole point of this test. serde ignores a key it
        // does not know, so a misspelled accountAccessToken does not fail: the
        // launch goes ahead with no token, and nobody finds out until a server
        // rejects the player.
        val body = JSONObject()
        AccountFields.of(AccountSession.Online("Moza", "uuid-1", "mc-token"))!!.putInto(body)

        assertEquals("mc-token", body.getString("accountAccessToken"))
        assertEquals("Moza", body.getString("accountUsername"))
        assertEquals("uuid-1", body.getString("accountUuid"))
        assertFalse(body.getBoolean("accountTokenSubstituted"))
        assertFalse(body.getBoolean("offlineAccountLogin"))
        assertEquals("exactly the five account keys, nothing else", 5, body.length())
    }

    @Test
    fun `an offline plan carries no token key at all`() {
        val body = JSONObject()
        AccountFields.of(AccountSession.Offline("Ahmed"))!!.putInto(body)

        assertFalse("no token field rather than an empty one", body.has("accountAccessToken"))
        assertTrue(body.getBoolean("accountTokenSubstituted"))
        assertTrue(body.getBoolean("offlineAccountLogin"))
        assertEquals(AccountFields.OFFLINE_UUID, body.getString("accountUuid"))
        assertEquals("four account keys, because there is no token", 4, body.length())
    }
}
