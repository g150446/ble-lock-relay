package io.github.blelockrelay.relay.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ManualKeyParserTest {
    // Made-up values (FakeKeys), never real ones.
    private val secretHex = "1011f8131415161718191a1b1c1d1e1f"

    private fun ok(uuid: String, secret: String, name: String? = null): SesameKey {
        val r = ManualKeyParser.parse(uuid, secret, name)
        assertTrue("expected Ok, got $r", r is QrParseResult.Ok)
        return (r as QrParseResult.Ok).key
    }

    private fun err(uuid: String, secret: String) =
        (ManualKeyParser.parse(uuid, secret, null) as QrParseResult.Err).error

    @Test
    fun `builds a SESAME 6 Pro key`() {
        val key = ok(FakeKeys.UUID_TEXT, secretHex, "玄関")
        assertEquals(21, key.productType)
        assertArrayEquals(FakeKeys.SECRET, key.secretKey())
        assertEquals(FakeKeys.UUID_TEXT, key.deviceUuid.toString())
        assertEquals(KeyLevel.UNSPECIFIED, key.level)
        assertEquals("0000", key.keyIndexHex())
        assertEquals("00000000", key.publicKeyHex())
        assertEquals("玄関", key.name)
    }

    @Test
    fun `accepts upper case, missing hyphens and stray spaces`() {
        val key = ok(" " + FakeKeys.UUID_TEXT.uppercase().replace("-", "") + "\n", secretHex.uppercase().chunked(8).joinToString(" "))
        assertEquals(FakeKeys.UUID_TEXT, key.deviceUuid.toString())
        assertArrayEquals(FakeKeys.SECRET, key.secretKey())
    }

    @Test
    fun `rejects malformed values`() {
        assertEquals(QrError.UUID_FORMAT, err("not-a-uuid", secretHex))
        assertEquals(QrError.UUID_FORMAT, err(FakeKeys.UUID_TEXT + "0", secretHex))
        assertEquals(QrError.SECRET_FORMAT, err(FakeKeys.UUID_TEXT, secretHex.dropLast(1)))
        assertEquals(QrError.SECRET_FORMAT, err(FakeKeys.UUID_TEXT, secretHex.dropLast(1) + "g"))
        assertEquals(QrError.SECRET_FORMAT, err(FakeKeys.UUID_TEXT, ""))
    }

    @Test
    fun `restricted and zero values are rejected like a QR`() {
        assertEquals(QrError.RESTRICTED_KEY, err(FakeKeys.UUID_TEXT, "10110000001415161718191a1b1c1d1e"))
        assertEquals(QrError.BAD_UUID, err("00000000-0000-0000-0000-000000000000", secretHex))
    }

    @Test
    fun `a QR cannot claim the unspecified level`() {
        assertEquals(QrError.BAD_LEVEL, (ShareQrParser.parse(FakeKeys.url(level = "255")) as QrParseResult.Err).error)
    }
}
