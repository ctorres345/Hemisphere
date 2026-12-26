package io.github.ctorres345.hemisphere.core.data.ftp

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Encrypts the password for its file. */
internal interface PasswordCipher {
    /** Throws [IOException] when the device cannot. */
    fun encrypt(password: String): String

    /** The password in [saved], or null when it cannot be read any more, as when the key is gone. */
    fun decrypt(saved: String): String?
}

/** AES-GCM with a key that Android's Keystore makes and keeps: it never leaves the device. */
internal class KeystorePasswordCipher : PasswordCipher {
    /** Once more with a new key when the old one no longer works, as after some system updates. */
    override fun encrypt(password: String): String =
        try {
            encryptWith(password, key())
        } catch (
            @Suppress("SwallowedException") e: GeneralSecurityException,
        ) {
            encryptAnew(password)
        } catch (
            @Suppress("SwallowedException") e: ProviderException,
        ) {
            encryptAnew(password)
        }

    /** Making a key takes the place of the one with the same name. */
    private fun encryptAnew(password: String): String =
        try {
            encryptWith(password, newKey())
        } catch (e: GeneralSecurityException) {
            throw IOException("the Keystore does not work", e)
        } catch (e: ProviderException) {
            throw IOException("the Keystore does not work", e)
        }

    private fun encryptWith(
        password: String,
        key: SecretKey,
    ): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        // The Keystore picks a new IV each time.
        return Base64.encodeToString(cipher.iv + cipher.doFinal(password.encodeToByteArray()), Base64.NO_WRAP)
    }

    override fun decrypt(saved: String): String? =
        try {
            val bytes = Base64.decode(saved, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES).decodeToString()
        } catch (
            @Suppress("SwallowedException") e: GeneralSecurityException, // another key, or a changed text
        ) {
            null
        } catch (
            @Suppress("SwallowedException") e: ProviderException, // the Keystore lost the key
        ) {
            null
        } catch (
            @Suppress("SwallowedException") e: IllegalArgumentException, // not what encrypt() writes
        ) {
            null
        }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        return store.getKey(ALIAS, null) as? SecretKey ?: newKey()
    }

    private fun newKey(): SecretKey {
        val spec =
            KeyGenParameterSpec
                .Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(KEY_BITS)
                .build()
        return KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "ftp-password"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_BITS = 256
        const val TAG_BITS = 128
        const val IV_BYTES = 12
    }
}
