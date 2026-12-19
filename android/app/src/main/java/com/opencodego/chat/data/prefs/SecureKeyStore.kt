package com.opencodego.chat.data.prefs

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the OpenCode Go API key encrypted with an AES-256-GCM key that never leaves
 * the Android Keystore. Only the ciphertext is written to SharedPreferences.
 */
class SecureKeyStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("opencode_chat_secure", Context.MODE_PRIVATE)

    private val _apiKey = MutableStateFlow(loadKey())
    val apiKey: StateFlow<String> = _apiKey.asStateFlow()

    val hasKey: Boolean get() = _apiKey.value.isNotBlank()

    fun save(rawKey: String) {
        val key = cleanKey(rawKey)
        if (key.isBlank()) {
            clear()
            return
        }
        val encrypted = runCatching { encrypt(key) }.getOrNull()
        if (encrypted != null) {
            prefs.edit().putString(KEY_CIPHERTEXT, encrypted).apply()
        }
        _apiKey.value = key
    }

    fun clear() {
        prefs.edit().remove(KEY_CIPHERTEXT).apply()
        _apiKey.value = ""
    }

    private fun loadKey(): String {
        val stored = prefs.getString(KEY_CIPHERTEXT, null) ?: return ""
        return runCatching { decrypt(stored) }.getOrDefault("")
    }

    private fun encrypt(plainText: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        return Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
    }

    private fun decrypt(stored: String): String {
        val parts = stored.split(":")
        if (parts.size != 2) return ""
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "opencode_chat_api_key"
        private const val KEY_CIPHERTEXT = "api_key_ciphertext"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        /** Removes accidental "Bearer " prefixes and surrounding whitespace. */
        fun cleanKey(raw: String): String {
            var key = raw.trim()
            if (key.startsWith("Bearer ", ignoreCase = true)) {
                key = key.substring(7).trim()
            }
            return key.filterNot { it.isWhitespace() }
        }
    }
}
