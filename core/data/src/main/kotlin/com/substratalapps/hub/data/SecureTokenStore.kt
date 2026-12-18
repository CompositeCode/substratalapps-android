package com.substratalapps.hub.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

private val Context.secureStore: DataStore<Preferences> by preferencesDataStore(name = "secure_session")

/**
 * Persists the rotating refresh token, encrypted with a hardware-backed Android Keystore AES-GCM
 * key (CLIENT-ARCHITECTURE §3). The file is excluded from backup (res/xml/data_extraction_rules).
 * Access tokens are never persisted.
 */
@Singleton
class SecureTokenStore @Inject constructor(@ApplicationContext private val context: Context) : SessionStore {
    private val refreshKey = stringPreferencesKey("refresh_token")
    private val userKey = stringPreferencesKey("user_id")
    private val sessionKey = stringPreferencesKey("session_id")

    override suspend fun read(): StoredSession? {
        val prefs = context.secureStore.data.first()
        val sealed = prefs[refreshKey] ?: return null
        val refreshToken = runCatching { decrypt(sealed) }.getOrNull() ?: return null
        return StoredSession(refreshToken, prefs[userKey] ?: return null, prefs[sessionKey] ?: return null)
    }

    /** One atomic edit, written before the new access token is used, so a crash can't lose the rotation. */
    override suspend fun write(session: StoredSession) {
        val sealed = encrypt(session.refreshToken)
        context.secureStore.edit {
            it[refreshKey] = sealed
            it[userKey] = session.userId
            it[sessionKey] = session.sessionId
        }
    }

    override suspend fun clear() {
        context.secureStore.edit { it.clear() }
    }

    private fun secretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION).apply { init(Cipher.ENCRYPT_MODE, secretKey()) }
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray())
        return Base64.encodeToString(sealed, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val bytes = Base64.decode(encoded, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(TRANSFORMATION).apply {
            init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes, 0, IV_BYTES))
        }
        return String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES))
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "substratal_session"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
