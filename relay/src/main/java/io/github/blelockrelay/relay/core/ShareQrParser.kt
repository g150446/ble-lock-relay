package io.github.blelockrelay.relay.core

import java.net.URI
import java.net.URISyntaxException
import java.net.URLDecoder
import java.nio.ByteBuffer
import java.util.Base64
import java.util.UUID

/** Why a share QR was not accepted. The values carry no part of the QR. */
enum class QrError {
    /** The text is longer than any share QR could be. */
    TOO_LONG,

    /** The text is not a URL with a query. */
    NOT_A_URL,

    /** The URL is a QR of another kind (`t` is not `sk`). */
    NOT_A_KEY_QR,

    /** There is no `sk`. The encrypted (10-minute) share QR looks like this. */
    MISSING_SK,

    /** A parameter appears more than once. */
    DUPLICATE_PARAMETER,

    /** `sk` is not valid Base64. */
    BAD_BASE64,

    /** `sk` does not decode to the 39 bytes of a SESAME 5-or-later key. */
    WRONG_LENGTH,

    /** The key is for another product than SESAME 6 Pro. */
    UNSUPPORTED_PRODUCT,

    /** The secret key contains `000000`: the SDK treats it as a restricted key that needs a server signature. */
    RESTRICTED_KEY,

    /** `l` is missing or not a known level. */
    BAD_LEVEL,

    /** `l` is 2 (guest). */
    GUEST_LEVEL,

    /** The device UUID is all zeros. */
    BAD_UUID,

    /** Manual entry: the UUID is not 32 hex digits (hyphens allowed). */
    UUID_FORMAT,

    /** Manual entry: the secret key is not 32 hex digits. */
    SECRET_FORMAT,
}

sealed interface QrParseResult {
    data class Ok(val key: SesameKey) : QrParseResult
    data class Err(val error: QrError) : QrParseResult
}

/**
 * Parses the key share QR of the official app.
 *
 * Mirrors `parseDeviceKeyFromUrl` in CANDY-HOUSE/biz.candyhouse.co `src/utils/biz3utils.js`:
 * `sk` is Base64 (spaces turned back into `+`), and for SESAME 5 and later decodes to
 * productType(1) secretKey(16) sesame2PublicKey(4) keyIndex(2) deviceUUID(16) = 39 bytes.
 * `l` is the level and `n` the name.
 *
 * Stricter than the original on purpose: exact length, SESAME 6 Pro only, no guest or restricted keys.
 */
object ShareQrParser {
    const val SESAME_6_PRO_PRODUCT_TYPE = 21
    const val KEY_BYTES = 39
    const val MAX_QR_TEXT_LENGTH = 2048
    const val MAX_NAME_LENGTH = 64

    fun parse(text: String): QrParseResult {
        if (text.length > MAX_QR_TEXT_LENGTH) return QrParseResult.Err(QrError.TOO_LONG)
        val rawQuery = try {
            URI(text.trim()).rawQuery
        } catch (_: URISyntaxException) {
            null
        } ?: return QrParseResult.Err(QrError.NOT_A_URL)

        val params = HashMap<String, String>()
        for (pair in rawQuery.split('&')) {
            if (pair.isEmpty()) continue
            val eq = pair.indexOf('=')
            val name = decode(if (eq < 0) pair else pair.substring(0, eq))
                ?: return QrParseResult.Err(QrError.NOT_A_URL)
            val value = decode(if (eq < 0) "" else pair.substring(eq + 1))
                ?: return QrParseResult.Err(QrError.NOT_A_URL)
            if (params.put(name, value) != null) return QrParseResult.Err(QrError.DUPLICATE_PARAMETER)
        }

        params["t"]?.let { if (it != "sk") return QrParseResult.Err(QrError.NOT_A_KEY_QR) }
        val sk = params["sk"]?.takeIf { it.isNotEmpty() } ?: return QrParseResult.Err(QrError.MISSING_SK)

        val bytes = try {
            Base64.getDecoder().decode(sk.replace(' ', '+'))
        } catch (_: IllegalArgumentException) {
            return QrParseResult.Err(QrError.BAD_BASE64)
        }

        val level = params["l"]?.toIntOrNull()?.let { KeyLevel.fromCode(it) }?.takeIf { it != KeyLevel.UNSPECIFIED }
        val result = decodeKeyBytes(bytes, level, sanitizeName(params["n"]))
        bytes.fill(0)
        return result
    }

    /**
     * Validates the 39-byte layout and builds a key. Used for the QR and again when the stored key is
     * read back, so both go through the same checks.
     */
    fun decodeKeyBytes(bytes: ByteArray, level: KeyLevel?, name: String?): QrParseResult {
        if (bytes.size != KEY_BYTES) return QrParseResult.Err(QrError.WRONG_LENGTH)
        val productType = bytes[0].toInt() and 0xFF
        if (productType != SESAME_6_PRO_PRODUCT_TYPE) return QrParseResult.Err(QrError.UNSUPPORTED_PRODUCT)

        val secret = bytes.copyOfRange(1, 17)
        try {
            // Same test as the SDK (CHBaseDevice.sesame2KeyData): the hex string contains "000000".
            if (secret.toHex().contains("000000")) return QrParseResult.Err(QrError.RESTRICTED_KEY)
            when (level) {
                null -> return QrParseResult.Err(QrError.BAD_LEVEL)
                KeyLevel.GUEST -> return QrParseResult.Err(QrError.GUEST_LEVEL)
                KeyLevel.OWNER, KeyLevel.MANAGER, KeyLevel.UNSPECIFIED -> Unit
            }
            val uuidBytes = bytes.copyOfRange(23, 39)
            if (uuidBytes.all { it == 0.toByte() }) return QrParseResult.Err(QrError.BAD_UUID)
            val buffer = ByteBuffer.wrap(uuidBytes)
            val uuid = UUID(buffer.long, buffer.long)
            return QrParseResult.Ok(
                SesameKey(
                    productType = productType,
                    secretKey = secret,
                    publicKey = bytes.copyOfRange(17, 21),
                    keyIndex = bytes.copyOfRange(21, 23),
                    deviceUuid = uuid,
                    level = level,
                    name = name,
                ),
            )
        } finally {
            secret.fill(0)
        }
    }

    /** The inverse of [decodeKeyBytes], for storage. The caller must wipe the result. */
    fun encodeKeyBytes(key: SesameKey): ByteArray {
        val out = ByteBuffer.allocate(KEY_BYTES)
        out.put(key.productType.toByte())
        val secret = key.secretKey()
        out.put(secret)
        secret.fill(0)
        out.put(key.publicKey())
        out.put(key.keyIndex())
        out.putLong(key.deviceUuid.mostSignificantBits)
        out.putLong(key.deviceUuid.leastSignificantBits)
        return out.array()
    }

    /** Keeps a display name printable and short. Returns null when nothing is left. */
    fun sanitizeName(raw: String?): String? {
        if (raw == null) return null
        val cleaned = buildString {
            var count = 0
            var i = 0
            while (i < raw.length && count < MAX_NAME_LENGTH) {
                val cp = raw.codePointAt(i)
                if (!Character.isISOControl(cp) && Character.getType(cp) != Character.FORMAT.toInt()) {
                    appendCodePoint(cp)
                    count++
                }
                i += Character.charCount(cp)
            }
        }.trim()
        return cleaned.ifEmpty { null }
    }

    private fun decode(s: String): String? = try {
        // The Charset overload needs API 33; the name overload works everywhere.
        URLDecoder.decode(s, "UTF-8")
    } catch (_: IllegalArgumentException) {
        null
    }
}
