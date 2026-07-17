package com.tiooooo.bincang.session

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

actual fun platformSecureStorage(kind: String): SessionStorage = InMemorySessionStorage()

actual fun clientPlatformCode(): String = "ANDROID"

class AndroidSessionStorage(context: Context, kind: String = "session") : SessionStorage {
    private val storageKind = kind.also(::requireSafeKind)
    private val preferences = context.getSharedPreferences("bincang_secure_$storageKind", Context.MODE_PRIVATE)
    private val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
    private val keyAlias = "bincang.$storageKind.v1"

    override fun read(): String? {
        val ciphertext = preferences.getString(CIPHERTEXT_KEY, null) ?: return null
        val iv = preferences.getString(IV_KEY, null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                encryptionKey(),
                GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP)),
            )
            cipher.doFinal(Base64.decode(ciphertext, Base64.NO_WRAP)).decodeToString()
        }.getOrElse {
            clear()
            null
        }
    }

    override fun write(value: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, encryptionKey())
        preferences.edit()
            .putString(CIPHERTEXT_KEY, Base64.encodeToString(cipher.doFinal(value.encodeToByteArray()), Base64.NO_WRAP))
            .putString(IV_KEY, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()
    }

    override fun clear() {
        preferences.edit().remove(CIPHERTEXT_KEY).remove(IV_KEY).apply()
    }

    private fun encryptionKey(): SecretKey = (keyStore.getKey(keyAlias, null) as? SecretKey) ?: run {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        generator.generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val CIPHERTEXT_KEY = "session_ciphertext"
        const val IV_KEY = "session_iv"
    }
}

private fun requireSafeKind(kind: String) {
    require(kind.isNotBlank() && kind.all { it.isLetterOrDigit() || it == '_' }) { "Invalid secure storage kind" }
}
