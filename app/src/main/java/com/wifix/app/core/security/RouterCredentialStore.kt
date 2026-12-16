package com.wifix.app.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.preferences.core.booleanPreferencesKey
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

private val Context.routerCredDataStore by preferencesDataStore(name = "wifix_router_creds_secure")

data class RouterConnectionConfig(
    val host: String = "192.168.1.1",
    val port: Int = 80,
    val useHttps: Boolean = false,
    val username: String = "root",
    val password: String = ""
) {
    val hasCredentials: Boolean
        get() = host.isNotBlank() && username.isNotBlank()
}

/**
 * Encrypts local router admin credentials with AES-256-GCM backed by Android Keystore.
 * Zero hardcoded passwords; strictly local on-device storage.
 */
class RouterCredentialStore(private val context: Context) {

    private val keyHost = stringPreferencesKey("router_host")
    private val keyPort = intPreferencesKey("router_port")
    private val keyUseHttps = booleanPreferencesKey("router_https")
    private val keyUsername = stringPreferencesKey("router_user")
    private val keyPasswordEnc = stringPreferencesKey("router_pass_gcm")

    val configFlow: Flow<RouterConnectionConfig> = context.routerCredDataStore.data.map { prefs ->
        val encPass = prefs[keyPasswordEnc]
        val plainPass = if (!encPass.isNullOrBlank()) decrypt(encPass).orEmpty() else ""
        RouterConnectionConfig(
            host = prefs[keyHost] ?: "192.168.1.1",
            port = prefs[keyPort] ?: 80,
            useHttps = prefs[keyUseHttps] ?: false,
            username = prefs[keyUsername] ?: "root",
            password = plainPass
        )
    }

    suspend fun saveConfig(config: RouterConnectionConfig) {
        val encPass = if (config.password.isNotEmpty()) encrypt(config.password) else ""
        context.routerCredDataStore.edit { prefs ->
            prefs[keyHost] = config.host.trim()
            prefs[keyPort] = config.port.coerceIn(1, 65535)
            prefs[keyUseHttps] = config.useHttps
            prefs[keyUsername] = config.username.trim()
            prefs[keyPasswordEnc] = encPass
        }
    }

    suspend fun clearCredentials() {
        context.routerCredDataStore.edit { it.clear() }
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
        private const val KEY_ALIAS = "wifix_router_master_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
