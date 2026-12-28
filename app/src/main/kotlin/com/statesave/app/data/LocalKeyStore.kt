package com.statesave.app.data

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
 * Encrypts a user-provided Gemini API key (BYOK) locally using the Android Keystore
 * (AES-256-GCM) and stores the user's ordered free-tier fallback model chain.
 *
 * Keys stay strictly on-device — never placed in the APK, source, logs, or Firestore.
 */
class LocalKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getApiKey(): String? {
        val blob = prefs.getString(KEY_API_KEY_ENC, null) ?: return null
        return runCatching { decrypt(blob) }
            .getOrNull()
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    fun hasApiKey(): Boolean = !getApiKey().isNullOrBlank()

    fun maskedKeyPreview(): String? = maskApiKey(getApiKey())

    fun setApiKey(rawKey: String?): Boolean {
        val cleaned = rawKey?.trim().orEmpty()
        if (cleaned.isEmpty()) {
            clearApiKey()
            return true
        }
        return runCatching {
            val encrypted = encrypt(cleaned)
            prefs.edit().putString(KEY_API_KEY_ENC, encrypted).apply()
        }.isSuccess
    }

    fun clearApiKey() {
        prefs.edit().remove(KEY_API_KEY_ENC).apply()
    }

    fun getModelOrder(): List<String> {
        val raw = prefs.getString(KEY_MODEL_ORDER, null)
        return sanitizeModelOrder(raw)
    }

    fun setModelOrder(models: List<String>) {
        val cleaned = sanitizeModelOrder(models.joinToString(","))
        prefs.edit().putString(KEY_MODEL_ORDER, cleaned.joinToString(",")).apply()
    }

    fun resetModelOrder() {
        prefs.edit().remove(KEY_MODEL_ORDER).apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > 14) { "Invalid key blob" }
        val ivLen = combined[0].toInt() and 0xFF
        require(ivLen in 12..16 && combined.size > 1 + ivLen) { "Invalid IV" }
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    companion object {
        private const val PREFS_NAME = "statesave_secure_prefs"
        private const val KEY_API_KEY_ENC = "gemini_api_key_enc"
        private const val KEY_MODEL_ORDER = "gemini_model_order"
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "statesave_byok_aes"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        // Free-tier models only (billing not required on Gemini Developer API).
        val FREE_TIER_MODELS = listOf(
            "gemini-3.5-flash-lite",
            "gemini-3.8-flash",
            "gemini-4-hydrogen",
            "gemini-helium",
        )

        private val PAID_MODEL_REGEX = Regex("carbon|neon|argon", RegexOption.IGNORE_CASE)

        fun sanitizeModelOrder(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return FREE_TIER_MODELS
            val cleaned = raw.split(',')
                .map { it.trim() }
                .filter { it.isNotEmpty() && !PAID_MODEL_REGEX.containsMatchIn(it) }
                .distinct()
            return cleaned.ifEmpty { FREE_TIER_MODELS }
        }

        fun maskApiKey(key: String?): String? {
            val k = key?.trim().orEmpty()
            if (k.isEmpty()) return null
            if (k.length <= 8) return "••••" + k.takeLast(2)
            return "${k.take(4)}••••${k.takeLast(4)}"
        }
    }
}
