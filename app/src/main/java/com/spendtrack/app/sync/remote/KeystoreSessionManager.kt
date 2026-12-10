package com.spendtrack.app.sync.remote

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.jan.supabase.auth.SessionManager
import io.github.jan.supabase.auth.user.UserSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.security.InvalidKeyException
import java.security.KeyStore
import java.security.UnrecoverableKeyException
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore (`AES/GCM/NoPadding`) backed [SessionManager] for Supabase Auth sessions.
 * Never persists plaintext access or refresh tokens to SharedPreferences.
 */
class KeystoreSessionManager internal constructor(
    private val prefsProvider: () -> SharedPreferences,
    private val cipherEncrypt: ((ByteArray) -> String)? = null,
    private val cipherDecrypt: ((String) -> ByteArray)? = null,
) : SessionManager {
    constructor(context: Context) : this(
        prefsProvider = {
            context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        },
    )

    private val prefs: SharedPreferences by lazy(prefsProvider)
    private val json = Json { ignoreUnknownKeys = true }

    override suspend fun saveSession(session: UserSession) = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            val raw = json.encodeToString(UserSession.serializer(), session).toByteArray(Charsets.UTF_8)
            val encrypted = cipherEncrypt?.invoke(raw) ?: encrypt(raw)
            prefs.edit().putString(KEY_ENCRYPTED_SESSION, encrypted).commit()
            Unit
        }
    }

    override suspend fun loadSession(): UserSession =
        loadSessionOrNull() ?: error("No encrypted Supabase session stored")

    override suspend fun loadSessionOrNull(): UserSession? = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            val encoded = prefs.getString(KEY_ENCRYPTED_SESSION, null) ?: return@withContext null
            try {
                val plaintext = cipherDecrypt?.invoke(encoded) ?: decrypt(encoded)
                json.decodeFromString(UserSession.serializer(), plaintext.toString(Charsets.UTF_8))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (t: Throwable) {
                if (isPermanentSessionCorruption(t)) {
                    prefs.edit().remove(KEY_ENCRYPTED_SESSION).commit()
                    if (isKeyCorruption(t)) {
                        runCatching {
                            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
                        }
                    }
                }
                null
            }
        }
    }

    override suspend fun deleteSession() = withContext(Dispatchers.IO) {
        sessionMutex.withLock {
            prefs.edit().remove(KEY_ENCRYPTED_SESSION).commit()
            Unit
        }
    }

    private fun encrypt(plaintext: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): ByteArray {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > 13) { "Corrupted session payload" }
        val ivLen = combined[0].toInt() and 0xFF
        require(ivLen in 12..16 && combined.size > 1 + ivLen) { "Invalid IV length" }
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        private val sessionMutex = Mutex()
        private const val PREFS_NAME = "spendtrack_sync_session_enc"
        internal const val KEY_ENCRYPTED_SESSION = "session_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "spendwise_cloud_session_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"

        internal fun isPermanentSessionCorruption(error: Throwable): Boolean = when (error) {
            is AEADBadTagException,
            is UnrecoverableKeyException,
            is InvalidKeyException,
            is IllegalArgumentException,
            is SerializationException -> true
            else -> error.cause?.let(::isPermanentSessionCorruption) ?: false
        }

        private fun isKeyCorruption(error: Throwable): Boolean = when (error) {
            is UnrecoverableKeyException,
            is InvalidKeyException -> true
            else -> error.cause?.let(::isKeyCorruption) ?: false
        }
    }
}
