// 二改新增：LRC 原始字节解码为文本，支持 UTF-8/UTF-16 BOM 与 GB18030 回退
package dev.bilby.data

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets

/** 二改新增：解码结果。失败时表示文件编码无法识别或内容不是合法文本。 */
sealed interface LrcDecodeResult {
    data class Success(val text: String, val charsetName: String) : LrcDecodeResult
    data class Failure(val error: LrcParseError) : LrcDecodeResult
}

/** 二改新增：把用户选择的 .lrc 文件字节解码成文本。 */
object LrcDecoder {
    fun decode(bytes: ByteArray, maxChars: Int = LrcParser.DEFAULT_MAX_CHARS): LrcDecodeResult {
        if (bytes.isEmpty()) return LrcDecodeResult.Failure(LrcParseError.Empty)
        if (bytes.size > maxChars * 4 + 4) return LrcDecodeResult.Failure(LrcParseError.TooLarge)

        val bom = detectBom(bytes)
        if (bom != null) {
            val body = bytes.copyOfRange(bom.second, bytes.size)
            val text = runCatching { String(body, bom.first) }.getOrNull()
                ?: return LrcDecodeResult.Failure(LrcParseError.InvalidEncoding)
            return if (text.length > maxChars) {
                LrcDecodeResult.Failure(LrcParseError.TooLarge)
            } else {
                LrcDecodeResult.Success(text, bom.first.name())
            }
        }

        if (bytes.size >= 4 && bytes[0] == 0.toByte() && bytes[1] == 0.toByte()) {
            return decodeOrFail(String(bytes, StandardCharsets.UTF_16BE), StandardCharsets.UTF_16BE.name(), maxChars)
        }

        // UTF-8 严格校验，非 UTF-8 时回退 GB18030（GBK/GB2312 的超集，覆盖多数中文 LRC）。
        val utf8 = decodeStrict(bytes, StandardCharsets.UTF_8)
        if (utf8 != null) return decodeOrFail(utf8, StandardCharsets.UTF_8.name(), maxChars)

        val gb = decodeStrict(bytes, Charset.forName("GB18030"))
        if (gb != null) return decodeOrFail(gb, "GB18030", maxChars)

        return LrcDecodeResult.Failure(LrcParseError.InvalidEncoding)
    }

    private fun decodeOrFail(text: String, charsetName: String, maxChars: Int): LrcDecodeResult =
        if (text.length > maxChars) {
            LrcDecodeResult.Failure(LrcParseError.TooLarge)
        } else {
            LrcDecodeResult.Success(text, charsetName)
        }

    private fun decodeStrict(bytes: ByteArray, charset: Charset): String? =
        try {
            charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }

    private fun detectBom(bytes: ByteArray): Pair<Charset, Int>? {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return StandardCharsets.UTF_8 to 3
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return StandardCharsets.UTF_16BE to 2
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return StandardCharsets.UTF_16LE to 2
        }
        return null
    }
}
