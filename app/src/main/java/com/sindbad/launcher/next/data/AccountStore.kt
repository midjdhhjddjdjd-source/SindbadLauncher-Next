package com.sindbad.launcher.next.data

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** One signed-in account, as the app holds it between launches. */
data class AccountToken(
    val username: String,
    val uuid: String,
    val accessToken: String,
    val refreshToken: String?,
    /** Epoch millis. A token with no known expiry uses Long.MAX_VALUE. */
    val expiresAt: Long,
) {
    fun expiresWithin(millis: Long): Boolean = expiresAt - System.currentTimeMillis() <= millis
}

/**
 * The account blob, encrypted with a key the app cannot read out of the device.
 *
 * The key lives in the Android Keystore and never leaves it: the app asks the
 * Keystore to encrypt and decrypt, and what lands in the app's private directory
 * is a version byte, an IV and ciphertext. That is the difference between a token
 * that survives a backup, a rooted device or a careless copy, and one that does
 * not. SharedPreferences would have been the easy place and the wrong one.
 *
 * A blob that will not decrypt is a sign-in, not a crash: the key can be gone
 * because the device was restored, the lock screen changed, or the app's data was
 * moved. Every read answers null in that case and the caller asks the person to
 * sign in again.
 */
class AccountStore(private val context: Context) {

    private fun blobFile(): File = File(File(context.filesDir, "account"), "blob.bin")

    fun load(): AccountToken? {
        val file = blobFile()
        if (!file.isFile) return null
        return runCatching {
            val bytes = file.readBytes()
            if (bytes.size <= VERSION_BYTES + IV_BYTES) return null
            if (bytes[0] != VERSION) return null
            val iv = bytes.copyOfRange(VERSION_BYTES, VERSION_BYTES + IV_BYTES)
            val ciphertext = bytes.copyOfRange(VERSION_BYTES + IV_BYTES, bytes.size)
            val cipher = Cipher.getInstance(TRANSFORMATION).apply {
                init(Cipher.DECRYPT_MODE, key() ?: return null, GCMParameterSpec(TAG_BITS, iv))
            }
            val plain = cipher.doFinal(ciphertext)
            val json = JSONObject(String(plain, Charsets.UTF_8))
            AccountToken(
                username = json.optString("username"),
                uuid = json.optString("uuid"),
                accessToken = json.optString("accessToken"),
                refreshToken = if (json.isNull("refreshToken")) null else json.optString("refreshToken"),
                expiresAt = json.optLong("expiresAt", Long.MAX_VALUE),
            ).takeIf { it.accessToken.isNotBlank() }
                .also { KnownSecrets.remember(it?.accessToken) }
        }.onFailure { error ->
            // Not a crash: an unreadable blob means signing in again.
            Log.w(TAG, "the account blob could not be read: ${error.javaClass.simpleName}")
        }.getOrNull()
    }

    fun save(token: AccountToken) {
        val json = JSONObject()
            .put("username", token.username)
            .put("uuid", token.uuid)
            .put("accessToken", token.accessToken)
            .put("refreshToken", token.refreshToken ?: JSONObject.NULL)
            .put("expiresAt", token.expiresAt)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.ENCRYPT_MODE, key(create = true) ?: error("no keystore key"))
        }
        KnownSecrets.remember(token.accessToken)
        val ciphertext = cipher.doFinal(json.toString().toByteArray(Charsets.UTF_8))
        val file = blobFile()
        file.parentFile?.mkdirs()
        // Written to a temporary file and renamed, so a process that dies mid-write
        // leaves the previous blob rather than half of a new one.
        val temporary = File(file.parentFile, "blob.tmp")
        temporary.writeBytes(byteArrayOf(VERSION) + cipher.iv + ciphertext)
        if (!temporary.renameTo(file)) {
            temporary.copyTo(file, overwrite = true)
            temporary.delete()
        }
    }

    fun clear() {
        KnownSecrets.remember(null)
        runCatching { blobFile().delete() }
        runCatching { keyStore()?.deleteEntry(KEY_ALIAS) }
    }

    private fun key(create: Boolean = false): SecretKey? {
        val store = keyStore() ?: return null
        (store.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        if (!create) return null
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                // No user-authentication requirement: a launcher launches from a
                // notification or a widget, and a key that needs the lock screen
                // would make those paths fail with a prompt instead of a game.
                .setUserAuthenticationRequired(false)
                // API 28 and up: the key refuses to work while the device is locked.
                // It adds no prompt and no delay, and it closes the one case the choice
                // above leaves open, a decrypt with the screen off. When it refuses, the
                // blob answers null, which is the failure this store already chose.
                .apply {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        setUnlockedDeviceRequired(true)
                    }
                }
                .build(),
        )
        return generator.generateKey()
    }

    private fun keyStore(): KeyStore? = runCatching {
        KeyStore.getInstance(KEYSTORE).apply { load(null) }
    }.getOrNull()

    private companion object {
        const val TAG = "SindbadAccount"
        const val KEYSTORE = "AndroidKeyStore"
        const val KEY_ALIAS = "sindbad-account"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION: Byte = 1
        const val VERSION_BYTES = 1
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}

/**
 * The secrets the app currently knows about.
 *
 * One value, because there is one account. It exists so the gates that let text
 * out of the app do not each have to be handed a token: they ask this, and the
 * account store is the only thing that writes it.
 */
object KnownSecrets {

    @Volatile
    private var accessToken: String? = null

    fun remember(token: String?) {
        accessToken = token?.takeIf { it.isNotBlank() }
    }

    fun all(): List<String?> = listOf(accessToken)
}

/**
 * Removes secrets from text that is about to leave the app.
 *
 * A launch puts the access token in the JVM's argument array, so it can appear in
 * a log line or a command echo, and a report built from a launch is shared with
 * whoever reads the bug. This is the last gate before that text leaves: any
 * secret the app knows about is replaced, and the replacement says what it was so
 * a reader is not left wondering why a word vanished.
 */
object Redaction {

    const val PLACEHOLDER = "«redacted»"

    /** Builds text and redacts it in one step, so no caller can forget the second half. */
    fun redact(secrets: Collection<String?>, build: () -> String): String = redact(build(), secrets)

    fun redact(text: String, secrets: Collection<String?>): String {
        var result = text
        secrets.filterNotNull()
            .filter { it.isNotBlank() && it.length >= MIN_SECRET_LENGTH }
            .forEach { secret -> result = result.replace(secret, PLACEHOLDER) }
        return result
    }

    /** Long enough that a common word cannot be mistaken for a token. */
    private const val MIN_SECRET_LENGTH = 8
}
