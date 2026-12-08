package dev.cdenn.nearfield.core

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey

// Device-local AndroidKeyStore HMAC key; StrongBox when available, never leaves device.
object SecurityManager {

    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "near_field_hmac_v1"

    fun hmac(data: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(getOrCreateKey())
        return mac.doFinal(data)
    }

    fun verify(data: ByteArray, expected: ByteArray): Boolean =
        MessageDigest.isEqual(hmac(data), expected)

    fun ensureKey() {
        getOrCreateKey()
    }

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        return generateKey()
    }

    private fun generateKey(): SecretKey {
        // Prefer StrongBox, but not all secure elements support HMAC — and the
        // failure isn't always StrongBoxUnavailableException (some devices throw
        // ProviderException/KeyStoreException). Catch broadly and fall back to a
        // fresh TEE-backed key so key generation can never hard-crash.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            try {
                return buildKey(strongBox = true)
            } catch (_: Exception) {
            }
        }
        return buildKey(strongBox = false)
    }

    private fun buildKey(strongBox: Boolean): SecretKey {
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setKeySize(256)
            .setDigests(KeyProperties.DIGEST_SHA256)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) setIsStrongBoxBacked(strongBox)
            }
            .build()
        kg.init(spec)
        return kg.generateKey()
    }
}
