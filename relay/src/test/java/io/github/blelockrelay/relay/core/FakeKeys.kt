package io.github.blelockrelay.relay.core

import java.net.URLEncoder
import java.util.Base64

/**
 * Made-up key material for tests. None of these values belongs to a real lock.
 * Never replace them with values read from a real QR.
 */
object FakeKeys {
    /** 0x10..0x1F, except byte 2 = 0xF8 so the Base64 text contains a '+'. No "000000" in its hex. */
    val SECRET = ByteArray(16) { (0x10 + it).toByte() }.also { it[2] = 0xF8.toByte() }
    val PUBLIC = byteArrayOf(0x0A, 0x0B, 0x0C, 0x0D)
    val INDEX = byteArrayOf(0x00, 0x01)

    /** A made-up UUID: 01234567-89ab-cdef-0123-456789abcdef */
    val UUID_BYTES = byteArrayOf(
        0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte(),
        0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte(),
    )
    const val UUID_TEXT = "01234567-89ab-cdef-0123-456789abcdef"

    fun keyBytes(
        productType: Int = 21,
        secret: ByteArray = SECRET,
        uuid: ByteArray = UUID_BYTES,
    ): ByteArray = byteArrayOf(productType.toByte()) + secret + PUBLIC + INDEX + uuid

    fun base64(bytes: ByteArray = keyBytes()): String = Base64.getEncoder().encodeToString(bytes)

    /** A share URL like the official one. [rawSk] goes into the query as is (not percent-encoded). */
    fun url(rawSk: String? = base64(), level: String? = "0", name: String? = "Front door", type: String? = "sk"): String {
        val params = buildList {
            type?.let { add("t=$it") }
            rawSk?.let { add("sk=$it") }
            level?.let { add("l=$it") }
            name?.let { add("n=" + URLEncoder.encode(it, "UTF-8")) }
        }
        return "ssm://UI?" + params.joinToString("&")
    }
}
