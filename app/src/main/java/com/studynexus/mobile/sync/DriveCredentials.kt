package com.studynexus.mobile.sync

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts small secrets before they are written to storage. */
internal interface SecretBox {
    fun lock(plain: String): String
    fun unlock(locked: String): String
}

/** Uses a key that Android keeps in its own secure storage and never hands to the app. */
internal class KeystoreSecretBox(
    private val alias: String = "studynexus_drive_sign_in",
    private val loadKey: () -> SecretKey = { androidKey(alias) },
) : SecretBox {
    override fun lock(plain: String): String = guarded {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, loadKey()) }
        val sealed = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        base64.encodeToString(cipher.iv) + "." + base64.encodeToString(sealed)
    }

    override fun unlock(locked: String): String = guarded {
        val (iv, sealed) = locked.split('.', limit = 2).map { Base64.getDecoder().decode(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.DECRYPT_MODE, loadKey(), GCMParameterSpec(128, iv)) }
        String(cipher.doFinal(sealed), Charsets.UTF_8)
    }

    /** Android reports some key problems as runtime errors. */
    private fun <T> guarded(block: () -> T): T = try {
        block()
    } catch (e: RuntimeException) {
        throw GeneralSecurityException("The key can't be used.", e)
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        val base64: Base64.Encoder = Base64.getEncoder().withoutPadding()

        @Synchronized
        fun androidKey(alias: String): SecretKey {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (store.getKey(alias, null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(
                    KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build(),
                )
            }.generateKey()
        }
    }
}

/** The Google sign-in, encrypted in the app's private storage. */
internal class DriveTokenStore(private val prefs: SharedPreferences, private val box: SecretBox) {
    val hasTokens: Boolean
        get() = KEYS.any { !prefs.getString(it, null).isNullOrBlank() }

    fun accessToken(): String? = read(KEY_ACCESS_TOKEN)
    fun refreshToken(): String? = read(KEY_REFRESH_TOKEN)

    fun save(accessToken: String, refreshToken: String?) {
        // Both are encrypted before anything is written, so a failure leaves the old sign-in whole.
        val access = PREFIX + box.lock(accessToken)
        val refresh = refreshToken?.takeIf { it.isNotBlank() }?.let { PREFIX + box.lock(it) }
        prefs.edit().apply {
            putString(KEY_ACCESS_TOKEN, access)
            if (refresh != null) putString(KEY_REFRESH_TOKEN, refresh)
        }.apply()
    }

    /** Versions before 0.1.0-rc.1 stored the sign-in as plain text. */
    fun encryptOldTokens() {
        val plain = KEYS.mapNotNull { key -> prefs.getString(key, null)?.takeIf { it.isNotBlank() && !it.startsWith(PREFIX) }?.let { key to it } }
        if (plain.isEmpty()) return
        val locked = plain.map { (key, value) -> key to PREFIX + box.lock(value) }
        prefs.edit().apply { locked.forEach { (key, value) -> putString(key, value) } }.apply()
    }

    private fun read(key: String): String? {
        val stored = prefs.getString(key, null)?.takeIf { it.isNotBlank() } ?: return null
        return if (stored.startsWith(PREFIX)) box.unlock(stored.removePrefix(PREFIX)) else stored
    }

    private companion object {
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"
        val KEYS = listOf(KEY_ACCESS_TOKEN, KEY_REFRESH_TOKEN)

        /** Google's tokens never contain a colon. */
        const val PREFIX = "enc1:"
    }
}

/**
 * Remembers the one sign-in the user started. Any app or web page can open the app's return link,
 * so an answer only counts if it carries the random [state] of that sign-in, and only once.
 */
internal class PendingSignIn(private val prefs: SharedPreferences, private val now: () -> Long = System::currentTimeMillis) {
    data class Started(val state: String, val verifier: String)

    fun start(): Started {
        val started = Started(state = randomText(), verifier = randomText())
        prefs.edit()
            .putString(KEY_STATE, started.state)
            .putString(KEY_VERIFIER, started.verifier)
            .putLong(KEY_STARTED_AT, now())
            .apply()
        return started
    }

    /** The verifier of the sign-in that [state] belongs to, or null if it was not started here. */
    @Synchronized
    fun finish(state: String?): String? {
        val expected = prefs.getString(KEY_STATE, null) ?: return null
        val verifier = prefs.getString(KEY_VERIFIER, null) ?: return null
        val isOurs = state != null && MessageDigest.isEqual(state.toByteArray(), expected.toByteArray())
        if (!isOurs) return null
        val age = now() - prefs.getLong(KEY_STARTED_AT, 0L)
        clear()
        return verifier.takeIf { age in 0..MAX_AGE_MS }
    }

    fun clear() {
        prefs.edit().remove(KEY_STATE).remove(KEY_VERIFIER).remove(KEY_STARTED_AT).apply()
    }

    private fun randomText(): String {
        val bytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    companion object {
        const val MAX_AGE_MS = 15 * 60 * 1000L
        private const val KEY_STATE = "sign_in_state"
        private const val KEY_VERIFIER = "pkce_verifier"
        private const val KEY_STARTED_AT = "sign_in_started_at"
    }
}
