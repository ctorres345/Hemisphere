package io.github.ctorres345.hemisphere.core.ftp.engine

import org.apache.mina.core.buffer.IoBuffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class CommandLinesTest {
    /** What [sent] becomes, and how many aborts are in it, when it comes in two parts cut at [cut]. */
    private fun read(
        sent: ByteArray,
        cut: Int,
    ): Pair<ByteArray, Int> {
        val lines = CommandLines()
        var aborts = 0
        val passed =
            listOf(sent.copyOfRange(0, cut), sent.copyOfRange(cut, sent.size)).map { part ->
                val buffer = lines.read(IoBuffer.wrap(part))
                if (lines.takeAbort()) aborts++
                ByteArray(buffer.remaining()).also { buffer.get(it) }
            }
        return passed[0] + passed[1] to aborts
    }

    @Test
    fun `a name is never changed or taken for an abort, wherever the network cuts it`() {
        val names = listOf("\u00c5 2 abor", "\u0445 abor", "a abor", "ABOR", "\ud83c\udfae.gba", "ABORT")
        names.forEach { name ->
            val sent = "STOR $name\r\nDELE $name\r\n".toByteArray()
            sent.indices.forEach { cut ->
                val (passed, aborts) = read(sent, cut)
                assertArrayEquals("$name at $cut", sent, passed)
                assertEquals("$name at $cut", 0, aborts)
            }
        }
        // No UTF-8: FtpServer has to refuse the line, so it must see it.
        val latin = "DELE a\u00ffb\r\n".toByteArray(Charsets.ISO_8859_1)
        latin.indices.forEach { assertArrayEquals(latin, read(latin, it).first) }
    }

    @Test
    fun `an abort is found wherever the network cuts it, also with Telnet signals`() {
        listOf("ABOR", "abor  ", "\u00ff\u00f4\u00ff\u00f2ABOR", "\u00f2ABOR").forEach { abort ->
            val sent = "NOOP\r\n$abort\r\nNOOP\r\n".toByteArray(Charsets.ISO_8859_1)
            val plain = "NOOP\r\n${abort.filter { it < '\u00f0' }}\r\nNOOP\r\n".toByteArray()
            sent.indices.forEach { cut ->
                val (passed, aborts) = read(sent, cut)
                assertArrayEquals("$abort at $cut", plain, passed)
                assertEquals("$abort at $cut", 1, aborts)
            }
        }
    }
}
