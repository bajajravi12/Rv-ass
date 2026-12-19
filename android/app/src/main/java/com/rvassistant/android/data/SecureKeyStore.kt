package com.rvassistant.android.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the user's personal Gemini API key encrypted locally on-device using
 * the hardware-backed Android Keystore (AES-256-GCM). No extra dependencies required.
 * Keys are never logged, transmitted to third-party servers, or bundled in the APK.
 */
class SecureKeyStore(context: Context) {

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "rv_assistant_gemini_aes_key"
        private const val PREFS_NAME = "rv_secure_key_prefs"
        private const val PREF_ENCRYPTED_KEY = "enc_gemini_api_key"
        private const val PREF_IV = "enc_gemini_api_iv"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateSecretKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    fun saveApiKey(rawKey: String): Boolean {
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) {
            clearApiKey()
            return true
        }
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val encrypted = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
            val iv = cipher.iv
            prefs.edit()
                .putString(PREF_ENCRYPTED_KEY, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(PREF_IV, Base64.encodeToString(iv, Base64.NO_WRAP))
                .apply()
            true
        }.getOrDefault(false)
    }

    fun getApiKey(): String {
        val encB64 = prefs.getString(PREF_ENCRYPTED_KEY, null) ?: return ""
        val ivB64 = prefs.getString(PREF_IV, null) ?: return ""
        return runCatching {
            val encBytes = Base64.decode(encB64, Base64.NO_WRAP)
            val ivBytes = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, ivBytes))
            String(cipher.doFinal(encBytes), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun hasApiKey(): Boolean = prefs.contains(PREF_ENCRYPTED_KEY) && getApiKey().isNotBlank()

    fun clearApiKey() {
        prefs.edit().remove(PREF_ENCRYPTED_KEY).remove(PREF_IV).apply()
    }
}
