package com.example.data.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.data.model.AuthProvider
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

interface SessionStorage {
    fun save(session: AuthSession)
    fun load(): AuthSession?
    fun clear()
}

/**
 * Hardware-backed encrypted storage for Supabase session tokens using Android Keystore
 * AES-256-GCM. Stores only session metadata — never OTPs or service-role credentials.
 */
class EncryptedSessionStore(context: Context) : SessionStorage {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun save(session: AuthSession) {
        val json = JSONObject()
            .put("access_token", session.accessToken)
            .put("refresh_token", session.refreshToken)
            .put("expires_at", session.expiresAtEpochSec)
            .put("user_id", session.userId)
            .put("email", session.email)
            .put("auth_provider", session.authProvider.name)
            .toString()

        val encrypted = encrypt(json) ?: return
        prefs.edit()
            .putString(KEY_PAYLOAD, encrypted.first)
            .putString(KEY_IV, encrypted.second)
            .apply()
    }

    override fun load(): AuthSession? {
        val cipherText = prefs.getString(KEY_PAYLOAD, null) ?: return null
        val iv = prefs.getString(KEY_IV, null) ?: return null
        val plain = decrypt(cipherText, iv) ?: run {
            clear()
            return null
        }
        return runCatching {
            val obj = JSONObject(plain)
            val access = obj.getString("access_token")
            val refresh = obj.getString("refresh_token")
            val expiresAt = obj.getLong("expires_at")
            val userId = obj.getString("user_id")
            val email = obj.getString("email")
            val provider = runCatching {
                AuthProvider.valueOf(obj.getString("auth_provider"))
            }.getOrDefault(AuthProvider.EMAIL)
            if (access.isBlank() || refresh.isBlank() || userId.isBlank()) {
                clear()
                null
            } else {
                AuthSession(
                    accessToken = access,
                    refreshToken = refresh,
                    expiresAtEpochSec = expiresAt,
                    userId = userId,
                    email = email,
                    authProvider = provider
                )
            }
        }.getOrElse {
            clear()
            null
        }
    }

    override fun clear() {
        prefs.edit().clear().apply()
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): Pair<String, String>? = runCatching {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encryptedBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val encodedCipher = Base64.encodeToString(encryptedBytes, Base64.NO_WRAP)
        val encodedIv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        encodedCipher to encodedIv
    }.getOrNull()

    private fun decrypt(cipherBase64: String, ivBase64: String): String? = runCatching {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val key = keyStore.getKey(KEY_ALIAS, null) as? SecretKey ?: return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val ivBytes = Base64.decode(ivBase64, Base64.NO_WRAP)
        val cipherBytes = Base64.decode(cipherBase64, Base64.NO_WRAP)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, ivBytes))
        String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }.getOrNull()

    companion object {
        const val PREFS_NAME = "hyper_secure_session"
        private const val KEY_ALIAS = "hyper_esports_session_key_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128
        private const val KEY_PAYLOAD = "enc_session"
        private const val KEY_IV = "enc_iv"
    }
}
