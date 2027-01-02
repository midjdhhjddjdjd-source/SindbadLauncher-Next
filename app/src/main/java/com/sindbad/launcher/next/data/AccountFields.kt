package com.sindbad.launcher.next.data

import org.json.JSONObject

/**
 * The plan fields that say who is playing.
 *
 * Five fields, one decision: a signed-in session sends its own name, its uuid and
 * the token, and the plan is told the token is real; an offline session sends the
 * instance's name and the zero uuid and says the token is substituted. The plan
 * refuses the middle case, a signed-in session whose token is missing, so these
 * fields are built in one place rather than assembled at the call site.
 *
 * This is separated from the planner so the mapping can be tested without a
 * device: the mistake worth catching is a signed-in launch that still says
 * `accountTokenSubstituted = true`, which launches as somebody else rather than
 * failing.
 */
data class AccountFields(
    val username: String,
    val uuid: String,
    val accessToken: String?,
    val tokenSubstituted: Boolean,
    val offlineLogin: Boolean,
) {
    /**
     * Writes the five fields into a plan input body.
     *
     * The key names live here, in one place, because they are a wire contract
     * with serde on the other side and serde ignores a key it does not know: a
     * misspelled `accountAccessToken` would not fail, it would launch without the
     * token. The test pins the spelling for that reason.
     *
     * The token is written only when there is one. An offline launch sends no
     * token at all rather than a placeholder, and a signed-in launch that somehow
     * arrived without one is refused by the plan instead of being given a zero.
     */
    fun putInto(body: JSONObject) {
        body.put("accountUsername", username)
        body.put("accountUuid", uuid)
        body.put("accountTokenSubstituted", tokenSubstituted)
        body.put("offlineAccountLogin", offlineLogin)
        accessToken?.let { body.put("accountAccessToken", it) }
    }

    companion object {

        /** The uuid the launcher has always sent when nobody is signed in. */
        const val OFFLINE_UUID = "00000000-0000-0000-0000-000000000000"

        /** Null when the session refuses: a refusal has no fields to send. */
        fun of(session: AccountSession): AccountFields? = when (session) {
            is AccountSession.Online -> AccountFields(
                username = session.username,
                uuid = session.uuid,
                accessToken = session.accessToken,
                tokenSubstituted = false,
                offlineLogin = false,
            )

            is AccountSession.Offline -> AccountFields(
                username = session.name,
                uuid = OFFLINE_UUID,
                accessToken = null,
                tokenSubstituted = true,
                offlineLogin = true,
            )

            is AccountSession.Refused -> null
        }
    }
}
