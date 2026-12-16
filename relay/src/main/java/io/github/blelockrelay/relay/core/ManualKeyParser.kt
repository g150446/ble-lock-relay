package io.github.blelockrelay.relay.core

/**
 * Builds a SESAME 6 Pro key from the two values the official developer page shows
 * (biz.candyhouse.co → 開発者向け → デモ: デバイスUUID, デバイスシークレットキー).
 *
 * SESAME 5-family locks log in with the device UUID and secret key only: `CHSesame5Device` never reads
 * `keyIndex` or `sesame2PublicKey` (they are used by OS2 devices and the biometric "connect" capability).
 * Both are therefore filled with zeros. The result goes through the same checks as a QR
 * ([ShareQrParser.decodeKeyBytes]), including the restricted-key test.
 */
object ManualKeyParser {
    private val HEX32 = Regex("[0-9a-f]{32}")

    fun parse(uuidText: String, secretText: String, name: String?): QrParseResult {
        val uuidHex = uuidText.filterNot { it.isWhitespace() || it == '-' }.lowercase()
        if (!HEX32.matches(uuidHex)) return QrParseResult.Err(QrError.UUID_FORMAT)
        val secretHex = secretText.filterNot { it.isWhitespace() }.lowercase()
        if (!HEX32.matches(secretHex)) return QrParseResult.Err(QrError.SECRET_FORMAT)

        val bytes = ByteArray(ShareQrParser.KEY_BYTES)
        try {
            bytes[0] = ShareQrParser.SESAME_6_PRO_PRODUCT_TYPE.toByte()
            hexInto(secretHex, bytes, 1)
            // bytes 17..22: sesame2PublicKey and keyIndex stay zero.
            hexInto(uuidHex, bytes, 23)
            return ShareQrParser.decodeKeyBytes(bytes, KeyLevel.UNSPECIFIED, ShareQrParser.sanitizeName(name))
        } finally {
            bytes.fill(0)
        }
    }

    private fun hexInto(hex: String, out: ByteArray, offset: Int) {
        for (i in 0 until hex.length / 2) {
            out[offset + i] = ((Character.digit(hex[i * 2], 16) shl 4) or Character.digit(hex[i * 2 + 1], 16)).toByte()
        }
    }
}
