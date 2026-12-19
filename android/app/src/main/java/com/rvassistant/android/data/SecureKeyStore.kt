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
 * Stores up to 3 user-provided Gemini API keys encrypted locally on-device using
 * the hardware-backed Android Keystore (AES-256-GCM).
 * Keys are never logged, uploaded to GitHub, or transmitted to third-party servers.
 */
class SecureKeyStore(context: Context) {

    companion object {
        const val MAX_KEYS = 3
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "rv_assistant_gemini_aes_key"
        private const val PREFS_NAME = "rv_secure_key_prefs"
        private const val PREF_ENCRYPTED_KEY = "enc_gemini_api_key"
        private const val PREF_IV = "enc_gemini_api_iv"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
    }

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun encKeyName(slot: Int): String =
        if (slot == 0) PREF_ENCRYPTED_KEY else "${PREF_ENCRYPTED_KEY}_$slot"

    private fun ivKeyName(slot: Int): String =
        if (slot == 0) PREF_IV else "${PREF_IV}_$slot"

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

    fun saveApiKey(rawKey: String): Boolean = saveApiKeyAt(0, rawKey)

    fun saveApiKeyAt(slot: Int, rawKey: String): Boolean {
        val safeSlot = slot.coerceIn(0, MAX_KEYS - 1)
        val cleaned = rawKey.trim()
        if (cleaned.isEmpty()) {
            clearApiKeyAt(safeSlot)
            return true
        }
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
            val encrypted = cipher.doFinal(cleaned.toByteArray(Charsets.UTF_8))
            val iv = cipher.iv
            prefs.edit()
                .putString(encKeyName(safeSlot), Base64.encodeToString(encrypted, Base64.NO_WRAP))
                .putString(ivKeyName(safeSlot), Base64.encodeToString(iv, Base64.NO_WRAP))
                .apply()
            true
        }.getOrDefault(false)
    }

    fun getApiKey(): String = getApiKeyAt(0)

    fun getApiKeyAt(slot: Int): String {
        val safeSlot = slot.coerceIn(0, MAX_KEYS - 1)
        val encB64 = prefs.getString(encKeyName(safeSlot), null) ?: return ""
        val ivB64 = prefs.getString(ivKeyName(safeSlot), null) ?: return ""
        return runCatching {
            val encBytes = Base64.decode(encB64, Base64.NO_WRAP)
            val ivBytes = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, ivBytes))
            String(cipher.doFinal(encBytes), Charsets.UTF_8)
        }.getOrDefault("")
    }

    fun getAllApiKeys(): List<String> =
        (0 until MAX_KEYS)
            .map { getApiKeyAt(it).trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    fun getKeySlotsStatus(): List<Boolean> =
        (0 until MAX_KEYS).map { getApiKeyAt(it).isNotBlank() }

    fun hasApiKey(): Boolean = getAllApiKeys().isNotEmpty()

    fun clearApiKey() = clearApiKeyAt(0)

    fun clearApiKeyAt(slot: Int) {
        val safeSlot = slot.coerceIn(0, MAX_KEYS - 1)
        prefs.edit().remove(encKeyName(safeSlot)).remove(ivKeyName(safeSlot)).apply()
    }

    fun clearAllApiKeys() {
        val editor = prefs.edit()
        for (i in 0 until MAX_KEYS) {
            editor.remove(encKeyName(i)).remove(ivKeyName(i))
        }
        editor.apply()
    }
}
