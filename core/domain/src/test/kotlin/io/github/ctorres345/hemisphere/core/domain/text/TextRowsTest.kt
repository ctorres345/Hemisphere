package io.github.ctorres345.hemisphere.core.domain.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TextRowsTest {
    private fun rowsOf(text: String) =
        TextRows.of(text).let { rows -> (0 until rows.count).map { text.substring(rows.range(it)) } }

    @Test
    fun `each line is a row with its line break`() {
        assertEquals(listOf("a\n", "\n", "bc"), rowsOf("a\n\nbc"))
        assertEquals(listOf(""), rowsOf(""))
        assertEquals(listOf("a\n"), rowsOf("a\n"))
    }

    @Test
    fun `a very long line is cut, but never through an emoji`() {
        assertEquals(
            listOf(TextRows.MAX_ROW, TextRows.MAX_ROW, 5),
            rowsOf("x".repeat(2 * TextRows.MAX_ROW + 5)).map {
                it.length
            },
        )
        val text = "x".repeat(TextRows.MAX_ROW - 1) + "😀" + "y"
        assertEquals(listOf("x".repeat(TextRows.MAX_ROW - 1), "😀y"), rowsOf(text))
    }

    @Test
    fun `a place in the text is found in its row`() {
        val rows = TextRows.of("ab\ncd\n\ne")
        assertEquals(listOf(0, 0, 0, 1, 1, 1, 2, 3, 3), (0..8).map(rows::rowAt))
    }
}
