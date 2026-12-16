package com.wifix.app.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private val Context.relayConfigDataStore by preferencesDataStore(name = "wifix_relay_secure")

data class RelayServerConfig(
    val host: String = "",
    val udpPort: Int = 51880,
    val preSharedToken: String = ""
) {
    val isConfigured: Boolean
        get() = host.isNotBlank() && udpPort in 1..65535 && preSharedToken.length >= 12
}

/**
 * Stores Relay Server credentials with AES-256-GCM encryption backed by Android Keystore.
 * Zero hardcoded secrets; ciphertext + IV are persisted in private DataStore.
 */
class SecureTokenStore(private val context: Context) {

    private val keyHost = stringPreferencesKey("relay_host")
    private val keyPort = intPreferencesKey("relay_udp_port")
    private val keyTokenEnc = stringPreferencesKey("relay_token_gcm")

    val configFlow: Flow<RelayServerConfig> = context.relayConfigDataStore.data.map { prefs ->
        val host = prefs[keyHost].orEmpty()
        val port = prefs[keyPort] ?: 51880
        val enc = prefs[keyTokenEnc]
        val plainToken = if (!enc.isNullOrBlank()) decrypt(enc).orEmpty() else ""
        RelayServerConfig(host = host, udpPort = port, preSharedToken = plainToken)
    }

    suspend fun saveConfig(config: RelayServerConfig) {
        val cleanHost = config.host.trim()
        val cleanPort = config.udpPort.coerceIn(1, 65535)
        val cleanToken = config.preSharedToken.trim()
        val encryptedToken = if (cleanToken.isNotEmpty()) encrypt(cleanToken) else ""

        context.relayConfigDataStore.edit { prefs ->
            prefs[keyHost] = cleanHost
            prefs[keyPort] = cleanPort
            prefs[keyTokenEnc] = encryptedToken
        }
    }

    suspend fun clearConfig() {
        context.relayConfigDataStore.edit { it.clear() }
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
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

    private fun encrypt(plainText: String): String {
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
            val combined = ByteArray(1 + iv.size + ciphertext.size)
            combined[0] = iv.size.toByte()
            System.arraycopy(iv, 0, combined, 1, iv.size)
            System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
            Base64.encodeToString(combined, Base64.NO_WRAP)
        }.getOrDefault("")
    }

    private fun decrypt(encoded: String): String? {
        return runCatching {
            val combined = Base64.decode(encoded, Base64.NO_WRAP)
            if (combined.size < 14) return null
            val ivLen = combined[0].toInt() and 0xFF
            if (ivLen <= 0 || combined.size <= 1 + ivLen) return null
            val iv = combined.copyOfRange(1, 1 + ivLen)
            val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "wifix_relay_master_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
