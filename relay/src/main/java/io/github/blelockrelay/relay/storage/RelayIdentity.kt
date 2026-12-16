package io.github.blelockrelay.relay.storage

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.security.keystore.StrongBoxUnavailableException
import io.github.blelockrelay.protocol.Crypto
import io.github.blelockrelay.protocol.RelaySigner
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.ECGenParameterSpec

/**
 * The relay's own signing key: EC P-256 in Android Keystore, created on first use, never exportable.
 * Controllers learn its public key from the pairing QR and check every answer against it.
 */
class RelayIdentity : RelaySigner {

    private val privateKey: PrivateKey
    override val publicKey: String

    init {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!ks.containsAlias(ALIAS)) generate()
        privateKey = ks.getKey(ALIAS, null) as PrivateKey
        publicKey = Crypto.encodePublicKey(ks.getCertificate(ALIAS).publicKey)
    }

    val relayId: String get() = Crypto.idOf(publicKey)

    override fun sign(data: ByteArray): String = Crypto.sign(privateKey, data)

    private fun generate() {
        fun spec(strongBox: Boolean) = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setIsStrongBoxBacked(strongBox)
            .build()

        val gen = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE)
        try {
            gen.initialize(spec(strongBox = true))
            gen.generateKeyPair()
        } catch (_: StrongBoxUnavailableException) {
            gen.initialize(spec(strongBox = false))
            gen.generateKeyPair()
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "relay_identity_v1"
    }
}
