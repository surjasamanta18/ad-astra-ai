package com.astra.agent.core

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts provider credentials at rest with an AES-GCM key held by Android Keystore.
 * Values are encrypted before they are persisted in app-private preferences.
 */
class SecureCredentialStore internal constructor(private val prefs: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    )

    fun save(providerId: String, apiKey: String) {
        validateProviderId(providerId)
        require(apiKey.isNotBlank()) { "API key must not be blank." }
        prefs.edit().putString(providerId, encrypt(apiKey)).apply()
    }

    fun read(providerId: String): String? {
        validateProviderId(providerId)
        val stored = prefs.getString(providerId, null) ?: return null
        return decrypt(stored)
    }

    fun delete(providerId: String) {
        validateProviderId(providerId)
        prefs.edit().remove(providerId).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    private fun validateProviderId(providerId: String) {
        require(providerId.isNotBlank() && providerId.length <= 128) {
            "Provider ID must be between 1 and 128 characters."
        }
    }

    private fun encrypt(value: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(ciphertext, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val parts = encoded.split(":", limit = 2)
        require(parts.size == 2) { "Stored credential format is invalid." }
        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        require(iv.size == IV_BYTES) { "Stored credential IV is invalid." }
        val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    private fun getOrCreateKey(): SecretKey = synchronized(KEY_LOCK) {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return@synchronized it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        generator.generateKey()
    }

    companion object {
        private const val PREFS = "astra_secure_credentials"
        private const val KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "ad_astra_provider_credentials_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val IV_BYTES = 12
        private val KEY_LOCK = Any()
    }
}
