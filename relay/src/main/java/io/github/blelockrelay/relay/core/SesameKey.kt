package io.github.blelockrelay.relay.core

import java.util.UUID

/** Permission level of a shared key, as the `l` query parameter of the share QR carries it. */
enum class KeyLevel(val code: Int) {
    OWNER(0),
    MANAGER(1),
    GUEST(2),

    /** Entered by hand from the developer page, which does not say the level. Never accepted from a QR. */
    UNSPECIFIED(255);

    companion object {
        fun fromCode(code: Int): KeyLevel? = entries.firstOrNull { it.code == code }
    }
}

/**
 * A SESAME key taken from a share QR.
 *
 * It holds a secret. [toString] is redacted on purpose: never print the fields, and never put
 * them in a log, an exception message or a test fixture.
 */
class SesameKey(
    val productType: Int,
    secretKey: ByteArray,
    publicKey: ByteArray,
    keyIndex: ByteArray,
    val deviceUuid: UUID,
    val level: KeyLevel,
    val name: String?,
) {
    private val secret = secretKey.copyOf()
    private val pub = publicKey.copyOf()
    private val index = keyIndex.copyOf()

    init {
        require(secret.size == SECRET_KEY_SIZE) { "invalid secret key size" }
        require(pub.size == PUBLIC_KEY_SIZE) { "invalid public key size" }
        require(index.size == KEY_INDEX_SIZE) { "invalid key index size" }
    }

    fun secretKey(): ByteArray = secret.copyOf()
    fun publicKey(): ByteArray = pub.copyOf()
    fun keyIndex(): ByteArray = index.copyOf()

    /** Lower-case hex of the secret, as the SDK's `CHDevice.secretKey` expects it. */
    fun secretKeyHex(): String = secret.toHex()
    fun publicKeyHex(): String = pub.toHex()
    fun keyIndexHex(): String = index.toHex()

    /** Overwrites the secret held by this object. Best effort: copies already handed out are not reached. */
    fun wipe() {
        secret.fill(0)
    }

    override fun toString(): String = "SesameKey(productType=$productType, level=$level, <redacted>)"

    companion object {
        const val SECRET_KEY_SIZE = 16
        const val PUBLIC_KEY_SIZE = 4
        const val KEY_INDEX_SIZE = 2
        const val UUID_SIZE = 16
    }
}

internal fun ByteArray.toHex(): String {
    val digits = "0123456789abcdef"
    val out = CharArray(size * 2)
    for (i in indices) {
        val v = this[i].toInt() and 0xFF
        out[i * 2] = digits[v ushr 4]
        out[i * 2 + 1] = digits[v and 0x0F]
    }
    return String(out)
}
