package io.github.ctorres345.hemisphere.core.domain.files

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which names a search finds. */
class SearchNameTest {
    private fun assertFinds(
        typed: String,
        name: String,
    ) = assertTrue("'$typed' finds '$name'", NameQuery(typed).matches(name))

    private fun assertMisses(
        typed: String,
        name: String,
    ) = assertFalse("'$typed' finds '$name'", NameQuery(typed).matches(name))

    @Test
    fun `the text can be anywhere in the name, in any case`() {
        for (typed in listOf(
            "pocket",
            "RACER",
            "r tur",
            ".GBA",
            "(usa)",
        )) {
            assertFinds(typed, "Pocket Racer Turbo (USA).gba")
        }
        assertMisses("racer pocket", "Pocket Racer Turbo (USA).gba")
    }

    @Test
    fun `accents make no difference, typed or in the name, however the name writes them`() {
        assertFinds("cancion", "Canción.mp3")
        assertFinds("CANCIÓN", "cancion.mp3")
        assertFinds("canción", "Cancio\u0301n.mp3")
        assertFinds("pena", "PEÑA")
        assertFinds("istanbul", "\u0130STANBUL")
        assertFinds("ΟΔΟΣ", "οδός.txt")
    }

    @Test
    fun `the marks of other scripts are part of the letter`() {
        assertFinds("ポケモン", "ポケモン.gba")
        assertMisses("ホケモン", "ポケモン.gba")
    }

    @Test
    fun `spaces around the text do not count, and nothing typed finds nothing`() {
        assertFinds(" racer ", "Racer.gba")
        for (typed in listOf("", "  ")) {
            assertTrue(NameQuery(typed).isBlank)
            assertMisses(typed, "a b")
        }
    }
}
