package io.github.ctorres345.hemisphere.feature.settings.licenses

import org.junit.Assert.assertEquals
import org.junit.Test

class LicenseTextTest {
    @Test
    fun `lines broken to fit a page are joined, and blank lines split paragraphs`() {
        val text =
            """
            |  The GNU General Public License is a free, copyleft license for
            |software and other kinds of works.
            |
            |  Second paragraph.
            |
            """.trimMargin()

        assertEquals(
            listOf(
                "The GNU General Public License is a free, copyleft license for software and other kinds of works.",
                "Second paragraph.",
            ),
            licenseParagraphs(text),
        )
    }

    @Test
    fun `the lines of a title stay apart`() {
        assertEquals(
            listOf("GNU GENERAL PUBLIC LICENSE\nVersion 3, 29 June 2007"),
            licenseParagraphs("     GNU GENERAL PUBLIC LICENSE\n        Version 3, 29 June 2007\n \n"),
        )
    }
}
