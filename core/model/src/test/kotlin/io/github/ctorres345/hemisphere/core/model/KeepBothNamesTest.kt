package io.github.ctorres345.hemisphere.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepBothNamesTest {
    @Test
    fun `the number goes before the last dot, or at the end when the name has no stem of its own`() {
        assertEquals("a (2).txt", next("a.txt"))
        assertEquals("archive.tar (2).gz", next("archive.tar.gz"))
        assertEquals(".bashrc (2)", next(".bashrc"))
        assertEquals(".config (2).json", next(".config.json"))
        assertEquals("README (2)", next("README"))
        assertEquals("v1.2 (2)", next("v1.2", Entry.Kind.Folder))
    }

    @Test
    fun `a free name gets no number`() {
        assertEquals("a.txt", KeepBothNames.free("a.txt", Entry.Kind.File, VolumeLimits.NONE) { it == "b.txt" })
        assertEquals("a (2).txt", KeepBothNames.free("a.txt", Entry.Kind.File, VolumeLimits.NONE) { it == "a.txt" })
        assertEquals("a?.txt", KeepBothNames.free("a?.txt", Entry.Kind.File, VolumeLimits.FAT32) { it == "a?.txt" })
    }

    @Test
    fun `the first free number wins`() {
        assertEquals("a (4).txt", next("a.txt", taken = setOf("a (2).txt", "a (3).txt")))
        assertEquals("a (2) (2).txt", next("a (2).txt"))
    }

    @Test
    fun `a stem is cut by whole characters until the volume allows the name`() {
        val long = "x".repeat(251) + ".txt"
        assertEquals("x".repeat(247) + " (2).txt", next(long, limits = VolumeLimits.FAT32))

        val emoji = "\uD83D\uDE00".repeat(62) + ".txt"
        assertEquals("\uD83D\uDE00".repeat(61) + " (2).txt", next(emoji))
    }

    @Test
    fun `an extension with no room for a stem is cut too`() {
        val name = checkNotNull(next("a." + "e".repeat(253), limits = VolumeLimits.FAT32))

        assertTrue(name, name.startsWith("a.eee") && name.endsWith("e (2)"))
        assertEquals(255, name.length)
    }

    @Test
    fun `a name the volume never allows has none`() {
        assertNull(next("a?.txt", limits = VolumeLimits.FAT32))
    }

    private fun next(
        name: String,
        kind: Entry.Kind = Entry.Kind.File,
        limits: VolumeLimits = VolumeLimits.NONE,
        taken: Set<String> = emptySet(),
    ) = KeepBothNames.next(name, kind, limits) { it in taken }
}
