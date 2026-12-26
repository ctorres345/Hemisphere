package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.model.LineEnding
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.model.TextFormat
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * The text in these bytes, or null when they are not text. A byte order mark says the encoding. Without one it is
 * UTF-8 when all of it is valid, UTF-16 when it has zero bytes and reads well as that, else ISO-8859-1. An encoding
 * counts only when it gives the same bytes again, so opening and saving never changes a file. One too large to be
 * edited is not saved, so that is not checked for it.
 */
internal fun ByteArray.decodeText(): DecodedText? {
    val marked = MARKS.entries.firstOrNull { (_, mark) -> startsWith(mark) }?.let { strictly(it.key, hasMark = true) }
    return marked ?: if (0.toByte() in this) decodeUtf16() else decodeBytes()
}

private fun ByteArray.decodeBytes(): DecodedText? =
    strictly(TextEncoding.Utf8, hasMark = false) ?: strictly(TextEncoding.Latin1, hasMark = false)

/**
 * UTF-16 without a mark: the byte order in which more of the text is plain ASCII, as every other byte is then zero.
 * With hardly any ASCII it is more likely binary data, which often reads as rare Chinese characters.
 */
private fun ByteArray.decodeUtf16(): DecodedText? =
    listOf(TextEncoding.Utf16Le, TextEncoding.Utf16Be)
        .mapNotNull { strictly(it, hasMark = false) }
        .filter { decoded -> decoded.text.codePoints().allMatch(Character::isDefined) }
        .map { decoded -> decoded to decoded.text.count { it.code < ASCII_END } }
        .filter { (decoded, ascii) -> ascii * ASCII_IN >= decoded.text.length }
        .maxByOrNull { (_, ascii) -> ascii }
        ?.first

private fun ByteArray.strictly(
    encoding: TextEncoding,
    hasMark: Boolean,
): DecodedText? {
    val start = if (hasMark) MARKS.getValue(encoding).size else 0
    val raw = decodeOrNull(encoding.charset, start)?.takeIf(::looksLikeText) ?: return null
    val ending = lineEndingOf(raw)
    val text = if (ending == LineEnding.Mixed) raw else raw.withLineEnding(LineEnding.Lf)
    val decoded = DecodedText(text, TextFormat(encoding, hasMark, ending))
    return decoded.takeIf { size > MAX_EDIT_BYTES || it.text.encodeText(it.format).contentEquals(this) }
}

@Suppress("SwallowedException") // These bytes are not in that encoding.
private fun ByteArray.decodeOrNull(
    charset: Charset,
    start: Int,
): String? =
    try {
        charset
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(this, start, size - start))
            .toString()
    } catch (e: CharacterCodingException) {
        null
    }

/** No zero character, and hardly any other that text does not have. Log files have escape codes for colors. */
private fun looksLikeText(text: String): Boolean {
    var odd = 0
    for (char in text) {
        if (char == '\u0000') return false
        if (char < ' ' && char !in TEXT_CONTROLS) odd++
    }
    return odd * ODD_IN <= text.length
}

/** This text as the bytes of a file of [format], or null when that encoding does not have one of its characters. */
internal fun String.encodeText(format: TextFormat): ByteArray? {
    val mark = if (format.hasMark) MARKS[format.encoding] else null
    val bytes = withLineEnding(format.lineEnding).encodeOrNull(format.encoding.charset)
    return if (mark == null || bytes == null) bytes else mark + bytes
}

@Suppress("SwallowedException") // A character that the encoding does not have.
private fun String.encodeOrNull(charset: Charset): ByteArray? =
    try {
        val bytes =
            charset
                .newEncoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .encode(CharBuffer.wrap(this))
        ByteArray(bytes.remaining()).also(bytes::get)
    } catch (e: CharacterCodingException) {
        null
    }

private fun ByteArray.startsWith(mark: ByteArray): Boolean =
    size >= mark.size && mark.indices.all { this[it] == mark[it] }

private val TextEncoding.charset: Charset
    get() =
        when (this) {
            TextEncoding.Utf8 -> Charsets.UTF_8
            TextEncoding.Utf16Le -> Charsets.UTF_16LE
            TextEncoding.Utf16Be -> Charsets.UTF_16BE
            TextEncoding.Latin1 -> Charsets.ISO_8859_1
        }

private val MARKS =
    mapOf(
        TextEncoding.Utf8 to byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()),
        TextEncoding.Utf16Le to byteArrayOf(0xFF.toByte(), 0xFE.toByte()),
        TextEncoding.Utf16Be to byteArrayOf(0xFE.toByte(), 0xFF.toByte()),
    )

private const val ASCII_END = 0x80

/** One ASCII character in this many makes UTF-16 without a mark believable. */
private const val ASCII_IN = 5

/** One odd character in this many is still text. */
private const val ODD_IN = 100

private val TEXT_CONTROLS = setOf('\t', '\n', '\r', '\u000B', '\u000C', '\b', '\u001B', '\u001A')
