package io.github.blelockrelay.relay.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import io.github.blelockrelay.relay.core.KeyLevel
import io.github.blelockrelay.relay.core.QrParseResult
import io.github.blelockrelay.relay.core.SesameKey
import io.github.blelockrelay.relay.core.ShareQrParser
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the SESAME key encrypted with an AES-256-GCM key held by Android Keystore.
 *
 * - The file is in `noBackupFilesDir`, and the manifest turns backup and device transfer off as well.
 * - The Keystore key does not require user authentication or an unlocked device: the relay must work
 *   with the screen locked. Anyone who can run code as this app can therefore decrypt it.
 * - Error messages never contain key material.
 */
class KeyVault(context: Context) {

    private val file = File(context.noBackupFilesDir, FILE_NAME)

    fun exists(): Boolean = file.exists()

    @Synchronized
    fun save(key: SesameKey) {
        val plain = serialize(key)
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            cipher.updateAAD(AAD)
            val sealed = cipher.doFinal(plain)
            val iv = cipher.iv
            val out = ByteArrayOutputStream()
            DataOutputStream(out).use {
                it.writeByte(FORMAT_VERSION)
                it.writeByte(iv.size)
                it.write(iv)
                it.write(sealed)
            }
            val tmp = File(file.parentFile, "$FILE_NAME.tmp")
            tmp.writeBytes(out.toByteArray())
            if (!tmp.renameTo(file)) {
                tmp.delete()
                throw KeyVaultException("could not write the key file")
            }
        } finally {
            plain.fill(0)
        }
    }

    /** The stored key, or null if there is none. Throws [KeyVaultException] if it cannot be read. */
    @Synchronized
    fun load(): SesameKey? {
        if (!file.exists()) return null
        val bytes = file.readBytes()
        val plain = try {
            DataInputStream(bytes.inputStream()).use { input ->
                if (input.readUnsignedByte() != FORMAT_VERSION) throw KeyVaultException("unknown key file format")
                val iv = ByteArray(input.readUnsignedByte()).also { input.readFully(it) }
                val sealed = input.readBytes()
                val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                val secret = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
                    ?: throw KeyVaultException("the Keystore key is missing")
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(TAG_BITS, iv))
                cipher.updateAAD(AAD)
                cipher.doFinal(sealed)
            }
        } catch (e: KeyVaultException) {
            throw e
        } catch (e: Exception) {
            // Only the exception type: its message could in theory describe the data.
            throw KeyVaultException("could not decrypt the key file (${e.javaClass.simpleName})")
        }
        try {
            return deserialize(plain)
        } finally {
            plain.fill(0)
        }
    }

    /** Removes the key file and the Keystore key. Does not touch the lock itself. */
    @Synchronized
    fun delete() {
        file.delete()
        File(file.parentFile, "$FILE_NAME.tmp").delete()
        try {
            KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }.deleteEntry(KEY_ALIAS)
        } catch (_: java.security.GeneralSecurityException) {
            // Without the file the entry is useless anyway.
        } catch (_: java.io.IOException) {
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return try {
            generateKey(strongBox = true)
        } catch (_: StrongBoxUnavailableException) {
            generateKey(strongBox = false)
        }
    }

    private fun generateKey(strongBox: Boolean): SecretKey {
        val spec = KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .setIsStrongBoxBacked(strongBox)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            .apply { init(spec) }
            .generateKey()
    }

    private fun serialize(key: SesameKey): ByteArray {
        val raw = ShareQrParser.encodeKeyBytes(key)
        val out = ByteArrayOutputStream()
        try {
            DataOutputStream(out).use {
                it.write(raw)
                it.writeByte(key.level.code)
                it.writeUTF(key.name ?: "")
            }
            return out.toByteArray()
        } finally {
            raw.fill(0)
        }
    }

    private fun deserialize(plain: ByteArray): SesameKey {
        val raw = ByteArray(ShareQrParser.KEY_BYTES)
        try {
            DataInputStream(plain.inputStream()).use { input ->
                input.readFully(raw)
                val level = KeyLevel.fromCode(input.readUnsignedByte())
                val name = ShareQrParser.sanitizeName(input.readUTF())
                return when (val parsed = ShareQrParser.decodeKeyBytes(raw, level, name)) {
                    is QrParseResult.Ok -> parsed.key
                    is QrParseResult.Err -> throw KeyVaultException("the stored key is not valid (${parsed.error.name})")
                }
            }
        } catch (e: KeyVaultException) {
            throw e
        } catch (e: Exception) {
            throw KeyVaultException("the stored key is not valid (${e.javaClass.simpleName})")
        } finally {
            raw.fill(0)
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "ble_lock_relay_sesame_key_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
        private const val FORMAT_VERSION = 1
        private const val FILE_NAME = "sesame_key.bin"
        private val AAD = "ble-lock-relay/sesame-key/v1".toByteArray(Charsets.US_ASCII)
    }
}

class KeyVaultException(message: String) : Exception(message)
