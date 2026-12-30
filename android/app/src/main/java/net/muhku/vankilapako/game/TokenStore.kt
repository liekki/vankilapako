package net.muhku.vankilapako.game

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface TokenStore {
    /**
     * Null when there is no usable token. Throws when one exists but can't be read right now,
     * so that a temporary failure never replaces the player.
     */
    fun load(): String?
    fun save(token: String)
    fun clear()
}

/** Keeps the token in preferences, encrypted with a key that can't leave this phone. */
class KeystoreTokenStore(context: Context) : TokenStore {
    private val preferences = context.getSharedPreferences("player", Context.MODE_PRIVATE)
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    override fun load(): String? {
        val stored = preferences.getString(ENTRY, null) ?: return null
        val key = keyStore.getKey(KEY, null) as SecretKey? ?: return null
        val bytes = Base64.decode(stored, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, IV_BYTES))
        return try {
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
        } catch (_: AEADBadTagException) {
            null // Encrypted with a key that no longer exists.
        }
    }

    override fun save(token: String) {
        val cipher = Cipher.getInstance(ALGORITHM)
        cipher.init(Cipher.ENCRYPT_MODE, keyStore.getKey(KEY, null) ?: createKey())
        val bytes = cipher.iv + cipher.doFinal(token.toByteArray())
        preferences.edit(commit = true) { putString(ENTRY, Base64.encodeToString(bytes, Base64.NO_WRAP)) }
    }

    override fun clear() = preferences.edit(commit = true) { remove(ENTRY) }

    private fun createKey(): SecretKey {
        val purposes = KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(KEY, purposes)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEY = "player-token"
        const val ENTRY = "token"
        const val ALGORITHM = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
