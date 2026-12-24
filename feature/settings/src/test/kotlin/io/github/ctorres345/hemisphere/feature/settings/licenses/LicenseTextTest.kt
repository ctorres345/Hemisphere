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
    fun `list items stay apart`() {
        val text =
            """
            |    * Redistributions of source code must retain the above copyright
            |notice, this list of conditions and the following disclaimer.
            |    * Redistributions in binary form must reproduce the above
            |copyright notice.
            """.trimMargin()

        assertEquals(
            listOf(
                "* Redistributions of source code must retain the above copyright notice, " +
                    "this list of conditions and the following disclaimer.\n" +
                    "* Redistributions in binary form must reproduce the above copyright notice.",
            ),
            licenseParagraphs(text),
        )
    }

    @Test
    fun `a copyright line stays apart from what follows and what precedes it`() {
        val header =
            "Copyright (C) 2007 Free Software Foundation, Inc. <https://fsf.org/>\n" +
                "Everyone is permitted to copy and distribute verbatim copies"
        val appendix =
            "<one line to give the program's name and a brief idea of what it does.>\n" +
                "Copyright (C) <year>  <name of author>"

        assertEquals(listOf(header, appendix), licenseParagraphs("$header\n\n$appendix"))
    }

    @Test
    fun `the lines of a title stay apart`() {
        assertEquals(
            listOf("GNU GENERAL PUBLIC LICENSE\nVersion 3, 29 June 2007"),
            licenseParagraphs("     GNU GENERAL PUBLIC LICENSE\n        Version 3, 29 June 2007\n \n"),
        )
    }
}
