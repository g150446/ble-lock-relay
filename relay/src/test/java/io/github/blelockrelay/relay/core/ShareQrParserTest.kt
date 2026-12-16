package io.github.blelockrelay.relay.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLEncoder

class ShareQrParserTest {

    private fun ok(text: String): SesameKey {
        val result = ShareQrParser.parse(text)
        assertTrue("expected Ok, got $result", result is QrParseResult.Ok)
        return (result as QrParseResult.Ok).key
    }

    private fun err(text: String): QrError {
        val result = ShareQrParser.parse(text)
        assertTrue("expected Err, got $result", result is QrParseResult.Err)
        return (result as QrParseResult.Err).error
    }

    @Test
    fun `parses a valid SESAME 6 Pro share URL`() {
        val key = ok(FakeKeys.url())
        assertEquals(21, key.productType)
        assertArrayEquals(FakeKeys.SECRET, key.secretKey())
        assertArrayEquals(FakeKeys.PUBLIC, key.publicKey())
        assertArrayEquals(FakeKeys.INDEX, key.keyIndex())
        assertEquals(FakeKeys.UUID_TEXT, key.deviceUuid.toString())
        assertEquals(KeyLevel.OWNER, key.level)
        assertEquals("Front door", key.name)
    }

    @Test
    fun `hex forms match what the SDK expects`() {
        val key = ok(FakeKeys.url())
        assertEquals("1011f8131415161718191a1b1c1d1e1f", key.secretKeyHex())
        assertEquals("0a0b0c0d", key.publicKeyHex())
        assertEquals("0001", key.keyIndexHex())
    }

    @Test
    fun `a raw plus in sk survives URL decoding`() {
        val sk = FakeKeys.base64()
        assertTrue("fixture must contain '+'", sk.contains('+'))
        // URL decoding turns '+' into a space; the parser turns it back, as biz3utils.js does.
        assertArrayEquals(FakeKeys.SECRET, ok(FakeKeys.url(rawSk = sk)).secretKey())
    }

    @Test
    fun `a percent-encoded sk is accepted`() {
        val sk = URLEncoder.encode(FakeKeys.base64(), "UTF-8")
        assertArrayEquals(FakeKeys.SECRET, ok(FakeKeys.url(rawSk = sk)).secretKey())
    }

    @Test
    fun `manager level is accepted`() {
        assertEquals(KeyLevel.MANAGER, ok(FakeKeys.url(level = "1")).level)
    }

    @Test
    fun `missing t is accepted when sk is there`() {
        ok(FakeKeys.url(type = null))
    }

    @Test
    fun `missing sk asks for an unencrypted QR`() {
        assertEquals(QrError.MISSING_SK, err(FakeKeys.url(rawSk = null)))
        assertEquals(QrError.MISSING_SK, err(FakeKeys.url(rawSk = "")))
    }

    @Test
    fun `another QR type is refused`() {
        assertEquals(QrError.NOT_A_KEY_QR, err(FakeKeys.url(type = "friend")))
    }

    @Test
    fun `not a URL`() {
        assertEquals(QrError.NOT_A_URL, err("hello"))
        assertEquals(QrError.NOT_A_URL, err("ssm://UI"))
        assertEquals(QrError.NOT_A_URL, err("ssm://UI?sk=%zz"))
    }

    @Test
    fun `too long`() {
        assertEquals(QrError.TOO_LONG, err(FakeKeys.url() + "&x=" + "a".repeat(ShareQrParser.MAX_QR_TEXT_LENGTH)))
    }

    @Test
    fun `duplicate parameters are refused`() {
        assertEquals(QrError.DUPLICATE_PARAMETER, err(FakeKeys.url() + "&l=1"))
    }

    @Test
    fun `bad base64`() {
        assertEquals(QrError.BAD_BASE64, err(FakeKeys.url(rawSk = "!!!!")))
    }

    @Test
    fun `wrong length`() {
        val bytes = FakeKeys.keyBytes()
        assertEquals(QrError.WRONG_LENGTH, err(FakeKeys.url(rawSk = FakeKeys.base64(bytes.copyOf(38)))))
        assertEquals(QrError.WRONG_LENGTH, err(FakeKeys.url(rawSk = FakeKeys.base64(bytes + 0x00))))
        // The OS2 layout (99 bytes) is not accepted either.
        assertEquals(QrError.WRONG_LENGTH, err(FakeKeys.url(rawSk = FakeKeys.base64(ByteArray(99) { 1 }))))
    }

    @Test
    fun `other products are refused`() {
        for (type in listOf(5, 7, 16, 20, 32)) {
            assertEquals(QrError.UNSUPPORTED_PRODUCT, err(FakeKeys.url(rawSk = FakeKeys.base64(FakeKeys.keyBytes(productType = type)))))
        }
    }

    @Test
    fun `restricted keys are refused`() {
        val aligned = FakeKeys.SECRET.copyOf().also { it[4] = 0; it[5] = 0; it[6] = 0 }
        assertEquals(QrError.RESTRICTED_KEY, err(FakeKeys.url(rawSk = FakeKeys.base64(FakeKeys.keyBytes(secret = aligned)))))
    }

    @Test
    fun `restricted test is on the hex string, like the SDK`() {
        // a0 00 00 0b -> "a000000b" contains "000000" across byte boundaries.
        val straddling = FakeKeys.SECRET.copyOf().also {
            it[4] = 0xA0.toByte(); it[5] = 0; it[6] = 0; it[7] = 0x0B
        }
        assertEquals(QrError.RESTRICTED_KEY, err(FakeKeys.url(rawSk = FakeKeys.base64(FakeKeys.keyBytes(secret = straddling)))))
        // a0 00 0b -> "a0000b" has only four zeros: fine.
        val fine = FakeKeys.SECRET.copyOf().also { it[4] = 0xA0.toByte(); it[5] = 0; it[6] = 0x0B }
        ok(FakeKeys.url(rawSk = FakeKeys.base64(FakeKeys.keyBytes(secret = fine))))
    }

    @Test
    fun `guest level is refused`() {
        assertEquals(QrError.GUEST_LEVEL, err(FakeKeys.url(level = "2")))
    }

    @Test
    fun `missing or unknown level is refused`() {
        assertEquals(QrError.BAD_LEVEL, err(FakeKeys.url(level = null)))
        assertEquals(QrError.BAD_LEVEL, err(FakeKeys.url(level = "3")))
        assertEquals(QrError.BAD_LEVEL, err(FakeKeys.url(level = "owner")))
    }

    @Test
    fun `all-zero UUID is refused`() {
        assertEquals(QrError.BAD_UUID, err(FakeKeys.url(rawSk = FakeKeys.base64(FakeKeys.keyBytes(uuid = ByteArray(16))))))
    }

    @Test
    fun `name is cleaned`() {
        assertEquals("ab", ShareQrParser.sanitizeName("a\nb"))
        assertEquals("ab", ShareQrParser.sanitizeName("a‮b"))
        assertNull(ShareQrParser.sanitizeName("  "))
        assertNull(ShareQrParser.sanitizeName(null))
        assertEquals(ShareQrParser.MAX_NAME_LENGTH, ShareQrParser.sanitizeName("x".repeat(500))!!.length)
        assertEquals("玄関", ok(FakeKeys.url(name = "玄関")).name)
        assertNull(ok(FakeKeys.url(name = null)).name)
    }

    @Test
    fun `encode and decode round trip`() {
        val key = ok(FakeKeys.url(level = "1"))
        val bytes = ShareQrParser.encodeKeyBytes(key)
        assertArrayEquals(FakeKeys.keyBytes(), bytes)
        val again = (ShareQrParser.decodeKeyBytes(bytes, key.level, key.name) as QrParseResult.Ok).key
        assertArrayEquals(key.secretKey(), again.secretKey())
        assertEquals(key.deviceUuid, again.deviceUuid)
    }

    @Test
    fun `toString does not reveal the key`() {
        val key = ok(FakeKeys.url())
        val text = key.toString() + QrParseResult.Ok(key).toString()
        assertFalse(text.contains(key.secretKeyHex()))
        assertFalse(text.contains(FakeKeys.UUID_TEXT))
        assertFalse(text.contains("Front door"))
    }

    @Test
    fun `wipe clears the secret`() {
        val key = ok(FakeKeys.url())
        key.wipe()
        assertArrayEquals(ByteArray(16), key.secretKey())
    }
}
