package com.zhou.kebiao.life.quzhi

import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 趣智校园（凯路水控）纯 Kotlin 协议工具集（参考 MIT 开源项目 yehu-imei/linyu）。
 * 包含密码/短信签名、蓝牙帧编解码、双布局状态解析、MAC 换算、嵌套 MD5 签名与 AES 结算解密。
 */
object QzSignUtils {
    fun encryptPassword(password: String): String {
        val md5 = md5Hex(password)
        return if (md5.length >= 10) md5.substring(md5.length - 10).uppercase() else md5.uppercase()
    }

    fun smsSecret(telephone: String): String {
        require(telephone.length == 11) { "请输入 11 位手机号" }
        return md5Hex(telephone.take(3) + telephone.takeLast(4) + "klcx")
    }

    fun md5Hex(input: String): String =
        MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
}

object QzBleSigner {
    private const val OUTER_KEY = "&key=sign-kailu-855c74a88b8b494187c99b08b8c9a744"

    private fun rawOf(params: Map<String, String?>): String =
        params.keys.sorted().joinToString("") { k -> k + (params[k] ?: return@joinToString "") }

    fun signParams(sessionKey: String, raw: String): String? {
        if (sessionKey.isEmpty()) return null
        val inner = QzSignUtils.md5Hex("$raw&key=$sessionKey")
        return QzSignUtils.md5Hex(inner + OUTER_KEY)
    }

    fun macType(type: Int, a1: Int): String =
        String.format("%02x%02x", type and 0xFF, a1 and 0xFF)

    fun signRateOrder(
        loginCode: String,
        telephone: String,
        deviceId: String,
        xfModel: String,
        randomNumber: String,
    ): String? = signParams(
        loginCode,
        rawOf(
            mapOf(
                "telephone" to telephone,
                "deviceId" to deviceId,
                "xfModel" to xfModel,
                "randomNumber" to randomNumber.lowercase(),
            )
        ),
    )

    fun signUpload(
        loginCode: String,
        telephone: String,
        xfData: String,
    ): String? = signParams(
        loginCode,
        rawOf(
            mapOf(
                "loginCode" to loginCode,
                "telephone" to telephone,
                "xfData" to xfData.lowercase(),
            )
        ),
    )

    fun signFail(
        loginCode: String,
        telephone: String,
        consumeDate: String,
    ): String? = signParams(
        loginCode,
        rawOf(
            mapOf(
                "consumeDate" to consumeDate,
                "loginCode" to loginCode,
                "telephone" to telephone,
            )
        ),
    )
}

object QzBleCrypto {
    private const val AES_KEY = "20210118klcx@002"
    private const val B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun decryptByAes(cipherText: String): String? {
        if (cipherText.isBlank()) return null
        return runCatching {
            val decoded = base64Decode(cipherText)
            val decrypted = if (decoded.size % 16 == 0 && decoded.isNotEmpty()) {
                val c = Cipher.getInstance("AES/ECB/NoPadding")
                c.init(Cipher.DECRYPT_MODE, SecretKeySpec(AES_KEY.toByteArray(Charsets.US_ASCII), "AES"))
                c.doFinal(decoded)
            } else {
                decoded
            }
            stripPaddingToText(decrypted).takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun stripPaddingToText(decrypted: ByteArray): String {
        val n = decrypted.size
        if (n == 0) return ""
        val last = decrypted[n - 1].toInt() and 0xFF
        var effective = decrypted
        if (last in 1..n) {
            val start = n - last
            for (i in n - 1 downTo start) {
                if ((decrypted[i].toInt() and 0xFF) != last) return ""
            }
            effective = decrypted.copyOf(n - last)
        }
        val zeroIdx = effective.indexOfFirst { it.toInt() == 0 }
        val end = if (zeroIdx >= 0) zeroIdx else effective.size
        return String(effective, 0, end, Charsets.UTF_8)
    }

    private fun base64Decode(input: String): ByteArray {
        val out = ByteArrayOutputStream()
        val quad = IntArray(4)
        var cnt = 0
        for (ch in input) {
            if (ch == '=') break
            val idx = B64.indexOf(ch)
            if (idx < 0) break
            quad[cnt++] = idx
            if (cnt == 4) {
                out.write(((quad[0] shl 2) or ((quad[1] and 0x30) shr 4)) and 0xFF)
                out.write((((quad[1] and 0x0F) shl 4) or ((quad[2] and 0x3C) shr 2)) and 0xFF)
                out.write((((quad[2] and 0x03) shl 6) or quad[3]) and 0xFF)
                cnt = 0
            }
        }
        if (cnt == 2) {
            out.write(((quad[0] shl 2) or ((quad[1] and 0x30) shr 4)) and 0xFF)
        } else if (cnt == 3) {
            out.write(((quad[0] shl 2) or ((quad[1] and 0x30) shr 4)) and 0xFF)
            out.write((((quad[1] and 0x0F) shl 4) or ((quad[2] and 0x3C) shr 2)) and 0xFF)
        }
        return out.toByteArray()
    }
}

object QzMacFormat {
    fun normalize(mac: String): String? {
        val hex = mac.filter { it.isLetterOrDigit() }
        if (hex.length != 12) return null
        if (!hex.all { it.isDigit() || it.uppercaseChar() in 'A'..'F' }) return null
        return hex.uppercase()
    }

    fun withColons(mac: String): String? =
        normalize(mac)?.chunked(2)?.joinToString(":")

    fun lookupVariants(mac: String): List<String> {
        val canon = normalize(mac) ?: return listOf(mac)
        val out = mutableListOf(mac)
        val plainLower = canon.lowercase()
        if (plainLower != mac) out += plainLower
        publicAddressOf(canon)?.let { derived ->
            val low = derived.lowercase()
            if (low !in out) out += low
        }
        return out
    }

    fun publicAddressOf(mac: String): String? {
        val canon = normalize(mac) ?: return null
        val first = canon.substring(0, 2).toIntOrNull(16) ?: return null
        if (first and 0xC0 == 0) return null
        return (first and 0x3F).toString(16).uppercase().padStart(2, '0') + canon.substring(2)
    }

    fun connectAddressFor(ledgerMac: String): String {
        val canon = normalize(ledgerMac) ?: return ledgerMac
        val first = canon.substring(0, 2).toIntOrNull(16) ?: return ledgerMac
        if (first and 0xC0 != 0) return canon
        return (first or 0xC0).toString(16).uppercase().padStart(2, '0') + canon.substring(2)
    }
}

object QzBleFrame {
    const val HEAD: Int = 0x60
    const val TAIL: Int = 0x16
    const val WIRE_START: Int = 0x23
    const val WIRE_END: Int = 0x0A
    private const val FLAG: Int = 0x80
    private const val HEX = "0123456789ABCDEF"

    fun build(cmd: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val len = data.size + 3
        val frame = ByteArray(data.size + 8)
        frame[0] = HEAD.toByte()
        frame[1] = 0
        frame[2] = len.toByte()
        frame[3] = FLAG.toByte()
        frame[4] = cmd.toByte()
        frame[5] = 0
        System.arraycopy(data, 0, frame, 6, data.size)
        var sum = 0
        for (b in data) sum += b.toInt() and 0xFF
        frame[6 + data.size] = ((sum + FLAG + cmd) % 256).toByte()
        frame[7 + data.size] = TAIL.toByte()
        return frame
    }

    fun toWire(frame: ByteArray): ByteArray {
        val hex = toHex(frame).toByteArray(Charsets.US_ASCII)
        val out = ByteArray(hex.size + 2)
        out[0] = WIRE_START.toByte()
        System.arraycopy(hex, 0, out, 1, hex.size)
        out[out.size - 1] = WIRE_END.toByte()
        return out
    }

    fun cmdToWire(cmd: Int, data: ByteArray = ByteArray(0)): ByteArray = toWire(build(cmd, data))

    fun parseWire(wire: ByteArray): ByteArray? {
        if (wire.isEmpty() || wire.last().toInt() and 0xFF != WIRE_END) return null
        val start = if (wire[0].toInt() and 0xFF == WIRE_START) 1 else 0
        val hexLen = wire.size - start - 1
        if (hexLen <= 0 || hexLen % 2 != 0) return null
        val frame = fromHex(String(wire, start, hexLen, Charsets.US_ASCII)) ?: return null
        return if (verify(frame)) frame else null
    }

    fun verify(frame: ByteArray): Boolean {
        if (frame.size < 8) return false
        if (frame[0].toInt() and 0xFF != HEAD) return false
        val len = frame[2].toInt() and 0xFF
        if (frame.size != len + 5) return false
        if (frame.last().toInt() and 0xFF != TAIL) return false
        val dataLen = len - 3
        if (dataLen < 0) return false
        var sum = 0
        for (i in 0 until dataLen) sum += frame[6 + i].toInt() and 0xFF
        val expected = (sum + (frame[3].toInt() and 0xFF) + (frame[4].toInt() and 0xFF)) % 256
        return (frame[frame.size - 2].toInt() and 0xFF) == expected
    }

    fun payloadOf(frame: ByteArray): ByteArray? {
        if (!verify(frame)) return null
        val dataLen = (frame[2].toInt() and 0xFF) - 3
        if (dataLen < 0) return null
        return frame.copyOfRange(6, 6 + dataLen)
    }

    fun cmdOf(frame: ByteArray): Int = frame[4].toInt() and 0xFF

    fun toHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xFF
            sb.append(HEX[v shr 4]).append(HEX[v and 0xF])
        }
        return sb.toString()
    }

    fun fromHex(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.length % 2 != 0) return null
        val out = ByteArray(clean.length / 2)
        for (i in out.indices) {
            val hi = hexVal(clean[i * 2]) ?: return null
            val lo = hexVal(clean[i * 2 + 1]) ?: return null
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    private fun hexVal(c: Char): Int? = when (c) {
        in '0'..'9' -> c - '0'
        in 'a'..'f' -> c - 'a' + 10
        in 'A'..'F' -> c - 'A' + 10
        else -> null
    }
}

data class QzDeviceQueryState(
    val protocolType: String,
    val randomNumber: String,
    val state: Int,
    val devType: Int,
    val a1: Int,
)

object QzDeviceQueryParser {
    fun requestData(): ByteArray = byteArrayOf(0)

    fun parse(payload: ByteArray): QzDeviceQueryState? {
        if (payload.isEmpty() || payload[0].toInt() and 0xFF != 0x80) return null
        return when {
            payload.size == 28 -> QzDeviceQueryState(
                protocolType = "",
                randomNumber = QzBleFrame.toHex(payload.copyOfRange(21, 23)),
                state = payload[19].toInt() and 0xFF,
                devType = payload[23].toInt() and 0xFF,
                a1 = payload[24].toInt() and 0xFF,
            )
            payload.size >= 31 -> QzDeviceQueryState(
                protocolType = String.format("%02X", payload[19].toInt() and 0xFF),
                randomNumber = QzBleFrame.toHex(payload.copyOfRange(24, 28)),
                state = payload[28].toInt() and 0xFF,
                devType = payload[29].toInt() and 0xFF,
                a1 = payload[30].toInt() and 0xFF,
            )
            else -> null
        }
    }
}

/**
 * 解析趣智校园贴纸二维码或手输设备码，返回 12 位大写 MAC/SN（例如 `C47F0EDDD7C0`）。
 */
fun parseQzQrSnCode(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    val afterComma = trimmed.substringAfterLast(',').trim().replace(":", "").replace("-", "").uppercase()
    if (Regex("[0-9A-F]{12}").matches(afterComma)) return afterComma
    // 兼容二维码 URL 中携带 12 位十六进制 MAC/SN
    val match = Regex("(?:^|[^0-9A-Fa-f])([0-9A-Fa-f]{12})(?:[^0-9A-Fa-f]|$)").find(trimmed.replace(":", ""))
    return match?.groupValues?.get(1)?.uppercase()
}
