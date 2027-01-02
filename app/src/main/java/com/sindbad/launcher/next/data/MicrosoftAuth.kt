package com.sindbad.launcher.next.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Signing in with a Microsoft account, the way Microsoft documents it.
 *
 * The chain is long because it is four systems in a row: Microsoft identity gives
 * an access token, Xbox Live turns it into an Xbox token, XSTS turns that into one
 * that names the Xbox account, and Minecraft services trades it for the Minecraft
 * token and the profile. Each step fails differently, and the useful thing a screen
 * can do is say which step broke rather than "sign-in failed".
 *
 * This is the device-code flow, not a web view: a launcher should never be a
 * password form, and a code typed on the person's own phone keeps the password
 * where it belongs.
 *
 * Nothing here stores anything. [AccountStore] is what keeps a token, encrypted.
 */
class MicrosoftAuth(private val clientId: String) {

    /** The code to show, with the two facts that make it checkable at a glance. */
    data class DeviceCode(
        val deviceCode: String,
        val userCode: String,
        val verificationUri: String,
        val expiresInSeconds: Int,
        val intervalSeconds: Int,
    )

    sealed interface Result {
        /** Show this to the person and start polling. */
        data class ShowCode(val code: DeviceCode) : Result

        data class SignedIn(val token: AccountToken) : Result

        /** Not finished on the other device yet; poll again after the interval. */
        data object Pending : Result

        /** Microsoft asked for a slower poll. */
        data object SlowDown : Result

        /** The code expired unused, or was declined on the other device. */
        data class Expired(val message: String) : Result

        /** A refusal a person can act on. */
        data class Refused(val reason: Reason, val detail: String) : Result

        /** Something the app could not make sense of. */
        data class Failed(val message: String) : Result
    }

    enum class Reason {
        NoXboxAccount,
        ChildAccount,
        Banned,
        NoGame,
        Network,
        Unexpected,
    }

    /** A step that ended in a refusal or a failure, carried out as an exception. */
    private class StepFailure(val result: Result) : Exception()

    // --- step 1: ask for a code -------------------------------------------------

    fun requestDeviceCode(): Result {
        val body = JSONObject()
            .put("client_id", clientId)
            .put("scope", SCOPE)
            .toString()
        val (status, text) = runCatching { MinecraftNet.postJson(DEVICE_CODE_URL, body) }
            .getOrElse { return Result.Failed(it.message ?: it.toString()) }
        if (status !in 200..299) {
            return Result.Failed("the device code request answered HTTP $status")
        }
        val json = runCatching { JSONObject(text) }.getOrNull()
            ?: return Result.Failed("the device code reply was not json")
        val code = json.optString("device_code")
        val userCode = json.optString("user_code")
        if (code.isBlank() || userCode.isBlank()) {
            return Result.Failed("the device code reply had no code in it")
        }
        return Result.ShowCode(
            DeviceCode(
                deviceCode = code,
                userCode = userCode,
                verificationUri = json.optString("verification_uri", "https://microsoft.com/link"),
                expiresInSeconds = json.optInt("expires_in", 900),
                intervalSeconds = json.optInt("interval", 5).coerceAtLeast(1),
            ),
        )
    }

    // --- step 2: poll until the person finishes ---------------------------------

    /**
     * One poll. Wait the code's interval between calls, and longer on [Result.SlowDown].
     */
    fun pollForToken(code: DeviceCode): Result {
        val body = JSONObject()
            .put("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
            .put("client_id", clientId)
            .put("device_code", code.deviceCode)
            .toString()
        val (status, text) = runCatching { MinecraftNet.postJson(TOKEN_URL, body) }
            .getOrElse { return Result.Refused(Reason.Network, it.message ?: it.toString()) }
        val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
        if (status in 200..299) {
            val access = json.optString("access_token")
            if (access.isBlank()) return Result.Failed("the token reply had no access token")
            return exchange(access, json.optString("refresh_token").ifBlank { null })
        }
        return when (json.optString("error")) {
            "authorization_pending" -> Result.Pending
            "slow_down" -> Result.SlowDown
            "expired_token" -> Result.Expired("the code expired before it was used")
            "authorization_declined" -> Result.Expired("the sign-in was declined on the other device")
            else -> Result.Failed(
                json.optString("error_description").ifBlank { "sign-in answered HTTP $status" },
            )
        }
    }

    /**
     * Refreshes an expired token. Same chain, different first step: a refresh
     * token instead of a device code.
     */
    fun refresh(refreshToken: String): Result {
        val body = JSONObject()
            .put("grant_type", "refresh_token")
            .put("client_id", clientId)
            .put("refresh_token", refreshToken)
            .put("scope", SCOPE)
            .toString()
        val (status, text) = runCatching { MinecraftNet.postJson(TOKEN_URL, body) }
            .getOrElse { return Result.Refused(Reason.Network, it.message ?: it.toString()) }
        val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
        if (status !in 200..299) {
            // A refused refresh is a sign-in, not a retry: the person has to be
            // asked, and the launch must not fall back to an offline name.
            return Result.Expired(json.optString("error_description", "the session expired"))
        }
        val access = json.optString("access_token")
        if (access.isBlank()) return Result.Failed("the refresh reply had no access token")
        return exchange(access, json.optString("refresh_token").ifBlank { refreshToken })
    }

    // --- steps 3 to 5: Xbox Live, XSTS, Minecraft -------------------------------

    private fun exchange(msAccessToken: String, refreshToken: String?): Result = try {
        val (xblToken, _) = xboxLive(msAccessToken)
        val (xstsToken, uhs) = xsts(xblToken)
        val (mcToken, expiresIn) = minecraftLogin(uhs, xstsToken)
        val profile = profile(mcToken)
        Result.SignedIn(
            AccountToken(
                username = profile.name,
                uuid = profile.id,
                accessToken = mcToken,
                refreshToken = refreshToken,
                expiresAt = System.currentTimeMillis() + expiresIn * 1000L,
            ),
        )
    } catch (stop: StepFailure) {
        stop.result
    } catch (error: Throwable) {
        Result.Failed(error.message ?: error.toString())
    }

    private fun xboxLive(msAccessToken: String): Pair<String, String> {
        val body = JSONObject()
            .put(
                "Properties",
                JSONObject()
                    .put("AuthMethod", "RPS")
                    .put("SiteName", "user.auth.xboxlive.com")
                    .put("RpsTicket", "d=$msAccessToken"),
            )
            .put("RelyingParty", "http://auth.xboxlive.com")
            .put("TokenType", "JWT")
            .toString()
        val (status, text) = MinecraftNet.postJson(XBL_URL, body)
        if (status !in 200..299) stop(Result.Refused(Reason.Unexpected, "Xbox Live answered HTTP $status"))
        val json = JSONObject(text)
        val token = json.optString("Token")
        val uhs = firstClaim(json)
        if (token.isBlank() || uhs.isBlank()) stop(Result.Failed("the Xbox Live reply had no token"))
        return token to uhs
    }

    private fun xsts(xblToken: String): Pair<String, String> {
        val body = JSONObject()
            .put("Properties", JSONObject().put("SandboxId", "RETAIL"))
            .put("RelyingParty", "rp://api.minecraftservices.com/")
            .put("TokenType", "JWT")
            .put("UserTokens", JSONArray().put(xblToken))
            .toString()
        val (status, text) = MinecraftNet.postJson(XSTS_URL, body)
        val json = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
        if (status !in 200..299) {
            // XErr is the only part of an XSTS refusal worth reading, and its values
            // are the ones a person can act on.
            stop(
                when (json.optLong("XErr", 0L)) {
                    2148916233L -> Result.Refused(
                        Reason.NoXboxAccount,
                        "this Microsoft account has no Xbox profile",
                    )
                    2148916238L -> Result.Refused(
                        Reason.ChildAccount,
                        "this is a child account and has to join a family first",
                    )
                    2148916227L -> Result.Refused(Reason.Banned, "this account is suspended")
                    else -> Result.Failed("XSTS answered HTTP $status")
                },
            )
        }
        val token = json.optString("Token")
        val uhs = firstClaim(json)
        if (token.isBlank() || uhs.isBlank()) stop(Result.Failed("the XSTS reply had no token"))
        return token to uhs
    }

    private fun minecraftLogin(uhs: String, xstsToken: String): Pair<String, Int> {
        val body = JSONObject().put("identityToken", "XBL3.0 x=$uhs;$xstsToken").toString()
        val (status, text) = MinecraftNet.postJson(MINECRAFT_LOGIN_URL, body)
        if (status == 404) stop(Result.Refused(Reason.NoGame, "this account does not own Minecraft"))
        if (status !in 200..299) {
            stop(Result.Failed("Minecraft services answered HTTP $status"))
        }
        val json = JSONObject(text)
        val token = json.optString("access_token")
        if (token.isBlank()) stop(Result.Failed("the Minecraft login reply had no token"))
        return token to json.optInt("expires_in", 86_400)
    }

    private data class Profile(val id: String, val name: String)

    private fun profile(mcToken: String): Profile {
        val (status, text) = MinecraftNet.getJson(
            PROFILE_URL,
            mapOf("Authorization" to "Bearer $mcToken"),
        )
        if (status !in 200..299) stop(Result.Failed("the profile request answered HTTP $status"))
        val json = JSONObject(text)
        val id = json.optString("id")
        val name = json.optString("name")
        if (id.isBlank() || name.isBlank()) stop(Result.Failed("the profile reply had no name"))
        return Profile(id = id, name = name)
    }

    private fun firstClaim(json: JSONObject): String =
        json.optJSONObject("DisplayClaims")
            ?.optJSONArray("xui")
            ?.optJSONObject(0)
            ?.optString("uhs")
            .orEmpty()

    /** Ends the chain with a result the caller can show. */
    private fun stop(result: Result): Nothing = throw StepFailure(result)

    private companion object {
        const val SCOPE = "XboxLive.signin offline_access"
        const val DEVICE_CODE_URL =
            "https://login.microsoftonline.com/consumers/oauth2/v2.0/devicecode"
        const val TOKEN_URL = "https://login.microsoftonline.com/consumers/oauth2/v2.0/token"
        const val XBL_URL = "https://user.auth.xboxlive.com/user/authenticate"
        const val XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize"
        const val MINECRAFT_LOGIN_URL =
            "https://api.minecraftservices.com/authentication/login_with_xbox"
        const val PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile"
    }
}
