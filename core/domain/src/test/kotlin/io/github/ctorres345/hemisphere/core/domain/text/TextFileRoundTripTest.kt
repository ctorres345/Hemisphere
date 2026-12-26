package io.github.ctorres345.hemisphere.core.domain.text

import io.github.ctorres345.hemisphere.core.model.LineEnding
import io.github.ctorres345.hemisphere.core.model.TextEncoding
import io.github.ctorres345.hemisphere.core.model.TextFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Opening a file and saving it with no change gives the same bytes. */
class TextFileRoundTripTest {
    private val marks =
        mapOf(
            TextEncoding.Utf8 to byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()),
            TextEncoding.Utf16Le to byteArrayOf(0xFF.toByte(), 0xFE.toByte()),
            TextEncoding.Utf16Be to byteArrayOf(0xFE.toByte(), 0xFF.toByte()),
        )
    private val charsets =
        mapOf(
            TextEncoding.Utf8 to Charsets.UTF_8,
            TextEncoding.Utf16Le to Charsets.UTF_16LE,
            TextEncoding.Utf16Be to Charsets.UTF_16BE,
            TextEncoding.Latin1 to Charsets.ISO_8859_1,
        )
    private val endings = mapOf(LineEnding.Lf to "\n", LineEnding.CrLf to "\r\n", LineEnding.Cr to "\r")

    private fun decoded(bytes: ByteArray): DecodedText = checkNotNull(bytes.decodeText())

    @Test
    fun `every encoding, mark, line ending and last line break comes back as it was`() {
        val formats =
            charsets.keys.flatMap { encoding ->
                listOf(false, encoding in marks).distinct().flatMap { mark ->
                    endings.keys.map { TextFormat(encoding, mark, it) }
                }
            }
        assertEquals(21, formats.size)
        for (format in formats) {
            assertComesBack(format, "[vidéo]\nsmooth = true\n\nshader = crt")
            assertComesBack(format, "[vidéo]\nsmooth = true\n\nshader = crt\n")
        }
    }

    private fun assertComesBack(
        format: TextFormat,
        text: String,
    ) {
        val mark = if (format.hasMark) marks.getValue(format.encoding) else ByteArray(0)
        val lines = text.replace("\n", endings.getValue(format.lineEnding))
        val bytes = mark + lines.toByteArray(charsets.getValue(format.encoding))

        val decoded = decoded(bytes)

        assertEquals(DecodedText(text, format), decoded)
        assertArrayEquals("$format", bytes, decoded.text.encodeText(decoded.format))
    }

    @Test
    fun `mixed line endings keep each of theirs, also after a change`() {
        val bytes = "a\r\nb\nc\rd".encodeToByteArray()
        val decoded = decoded(bytes)
        assertEquals(LineEnding.Mixed, decoded.format.lineEnding)
        assertArrayEquals(bytes, decoded.text.encodeText(decoded.format))
        assertEquals("a\r\nb\nc\rd\ne", (decoded.text + "\ne").encodeText(decoded.format)?.decodeToString())
    }

    @Test
    fun `an empty file and one with only a mark are text`() {
        assertEquals(DecodedText("", TextFormat()), decoded(ByteArray(0)))
        for ((encoding, mark) in marks) {
            assertEquals(DecodedText("", TextFormat(encoding, hasMark = true)), decoded(mark))
            assertArrayEquals(mark, "".encodeText(TextFormat(encoding, hasMark = true)))
        }
    }

    @Test
    fun `new and pasted lines get the file's own line ending`() {
        val format = TextFormat(lineEnding = LineEnding.CrLf)
        assertEquals("a\r\nb\r\nc\r\nd", "a\nb\r\nc\rd".encodeText(format)?.decodeToString())
    }

    @Test
    fun `other scripts and emoji come back`() {
        val text = "ゲーム 😀 игра"
        for (encoding in listOf(TextEncoding.Utf8, TextEncoding.Utf16Le, TextEncoding.Utf16Be)) {
            val bytes = marks.getValue(encoding) + text.toByteArray(charsets.getValue(encoding))
            assertEquals(text, decoded(bytes).text)
            assertArrayEquals(bytes, text.encodeText(TextFormat(encoding, hasMark = true)))
        }
        assertEquals("text $text", decoded("text $text".toByteArray(Charsets.UTF_16LE)).text)
        assertEquals("text $text", decoded("text $text".toByteArray(Charsets.UTF_16BE)).text)
    }

    @Test
    fun `a character the encoding does not have stops the save`() {
        assertNull("5 €".encodeText(TextFormat(TextEncoding.Latin1)))
        assertNotNull("5 €".encodeText(TextFormat(TextEncoding.Utf8)))
        assertNull("half \uD83D".encodeText(TextFormat(TextEncoding.Utf8)))
        assertNull("half \uD83D".encodeText(TextFormat(TextEncoding.Utf16Le)))
    }

    @Test
    fun `a log with color codes is text`() {
        val line = "\u001B[31mERROR\u001B[0m could not open the core\n"
        assertEquals(line.repeat(20), decoded(line.repeat(20).encodeToByteArray()).text)
    }

    @Test
    fun `binary content is not text`() {
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 0x0D)
        val zip = byteArrayOf(0x50, 0x4B, 3, 4, 20, 0, 0, 0, 8, 0) + ByteArray(20) { (it * 37).toByte() }
        val noise = ByteArray(5000) { (it * 7919 shr 3).toByte() }
        val controls = ByteArray(200) { (it % 8 + 1).toByte() }
        assertNull(png.decodeText())
        assertNull(zip.decodeText())
        assertNull(noise.decodeText())
        assertNull(controls.decodeText())
        assertNull(ByteArray(4096).decodeText())
        assertNull("SQLite format 3\u0000".encodeToByteArray().decodeText())
    }
}
