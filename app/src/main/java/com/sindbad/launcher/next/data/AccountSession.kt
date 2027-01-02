package com.sindbad.launcher.next.data

/** What a launch should do about the account, decided before the plan is built. */
sealed interface AccountSession {

    /** No account: play as the name the instance carries. */
    data class Offline(val name: String) : AccountSession

    /** A usable token, and the identity that goes with it. */
    data class Online(val username: String, val uuid: String, val accessToken: String) : AccountSession

    /**
     * Signed in, but the token could not be made usable. The launch refuses
     * rather than running offline: falling back would silently change who the
     * player is, which on a server is worse than not launching at all.
     */
    data class Refused(val reason: RefuseReason) : AccountSession
}

enum class RefuseReason {
    /** The refresh was refused: the person has to sign in again. */
    SessionExpired,

    /** The network failed while refreshing. Nothing is wrong with the account. */
    RefreshUnavailable,
}

/**
 * Decides between offline, online, and refusing, and refreshes only when it has to.
 *
 * The rule is the one that was agreed: refresh within five minutes of expiry and
 * no sooner, never in the background, and a refused refresh is a sign-in rather
 * than a quiet fallback to offline.
 *
 * The store and the network are both injected, so this decision is testable
 * without a device: the test that matters is the one where a refresh fails and the
 * launch must not become an offline launch with someone else's name.
 */
class AccountSessionResolver(
    private val tokenProvider: () -> AccountToken?,
    private val refresh: (String) -> MicrosoftAuth.Result,
    private val offlineName: String,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val refreshWindowMillis: Long = FIVE_MINUTES,
) {

    fun resolve(): AccountSession {
        val token = tokenProvider() ?: return AccountSession.Offline(offlineName)
        if (token.accessToken.isBlank()) return AccountSession.Offline(offlineName)
        if (token.expiresAt - nowMillis() > refreshWindowMillis) {
            return AccountSession.Online(token.username, token.uuid, token.accessToken)
        }
        val refreshToken = token.refreshToken
            ?: return AccountSession.Refused(RefuseReason.SessionExpired)
        return when (val refreshed = refresh(refreshToken)) {
            is MicrosoftAuth.Result.SignedIn -> AccountSession.Online(
                refreshed.token.username,
                refreshed.token.uuid,
                refreshed.token.accessToken,
            )
            is MicrosoftAuth.Result.Expired -> AccountSession.Refused(RefuseReason.SessionExpired)
            is MicrosoftAuth.Result.Refused ->
                if (refreshed.reason == MicrosoftAuth.Reason.Network) {
                    AccountSession.Refused(RefuseReason.RefreshUnavailable)
                } else {
                    AccountSession.Refused(RefuseReason.SessionExpired)
                }
            else -> AccountSession.Refused(RefuseReason.SessionExpired)
        }
    }

    private companion object {
        const val FIVE_MINUTES = 5 * 60 * 1000L
    }
}
