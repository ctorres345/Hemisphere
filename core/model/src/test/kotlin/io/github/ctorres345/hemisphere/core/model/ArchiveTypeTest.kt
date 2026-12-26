package io.github.ctorres345.hemisphere.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ArchiveTypeTest {
    @Test
    fun `the type comes from the end of the name, in any case`() {
        assertEquals(ArchiveType.Zip, ArchiveType.of("game.zip"))
        assertEquals(ArchiveType.Zip, ArchiveType.of("GAME.ZIP"))
        assertNull(ArchiveType.of("game.zip.txt"))
        assertNull(ArchiveType.of("gamezip"))
        assertNull(ArchiveType.of("zip"))
    }

    @Test
    fun `the longest ending counts, and all of it goes`() {
        val names =
            mapOf(
                "a.b.7z" to ArchiveType.SevenZip,
                "a.b.rar" to ArchiveType.Rar,
                "a.b.part03.RAR" to ArchiveType.Rar,
                "a.b.tar" to ArchiveType.Tar,
                "a.b.TAR.gz" to ArchiveType.TarGzip,
                "a.b.tgz" to ArchiveType.TarGzip,
                "a.b.tar.bz2" to ArchiveType.TarBzip2,
                "a.b.tbz2" to ArchiveType.TarBzip2,
                "a.b.tbz" to ArchiveType.TarBzip2,
                "a.b.tar.xz" to ArchiveType.TarXz,
                "a.b.txz" to ArchiveType.TarXz,
                "a.b.iso" to ArchiveType.Iso,
                "a.b.gz" to ArchiveType.Gzip,
                "a.b.bz2" to ArchiveType.Bzip2,
                "a.b.xz" to ArchiveType.Xz,
            )
        names.forEach { (name, type) ->
            assertEquals(name, type, ArchiveType.of(name))
            assertEquals(name, "a.b", ArchiveType.folderName(name))
        }
        assertEquals(ArchiveType.entries.toSet() - ArchiveType.Zip, names.values.toSet())
    }

    @Test
    fun `a name that leaves no folder name is no archive`() {
        assertNull(ArchiveType.of(".zip"))
        assertNull(ArchiveType.of("...zip"))
        assertNull(ArchiveType.of(" .zip"))
        assertNull(ArchiveType.of(".tar.gz"))
    }

    @Test
    fun `the folder is the name without its ending`() {
        assertEquals("my game v1.2", ArchiveType.folderName("my game v1.2.zip"))
        assertEquals("game", ArchiveType.folderName("game. .zip"))
    }

    @Test
    fun `any part of a set finds all of them in order`() {
        val new = listOf("a.part1.rar", "a.part2.rar", "A.PART10.RAR")
        val old = listOf("a.rar") + (0..99).map { "a.r%02d".format(it) } + "a.s00"
        val others = listOf("a.txt", "a.part1.zip", "ab.part1.rar", "b.r00", "a.r000", "a.part.rar", "a.part01.rar")
        val names = (new + old + others).shuffled(Random(1))

        for (part in new.take(2)) assertEquals(new, ArchiveType.partsOf(part, names))
        assertEquals(old, ArchiveType.partsOf("a.rar", names))
        assertEquals(listOf("a.part1.rar"), ArchiveType.partsOf("a.part1.rar", emptyList()))
    }

    @Test
    fun `what cannot be a part stands alone`() {
        assertEquals(listOf("b.rar"), ArchiveType.partsOf("b.rar", listOf("b.rar", "a.r00")))
        assertEquals(listOf("a.rar"), ArchiveType.partsOf("a.rar", listOf("a.rar", "a.zip", "a.z01", "a.z02")))
        assertEquals(listOf("a.zip"), ArchiveType.partsOf("a.zip", listOf("a.zip", "a.r00", "a.part1.rar")))
        assertEquals("part1", ArchiveType.folderName("part1.rar"))
        assertEquals(" .part1", ArchiveType.folderName(" .part1.rar"))
    }

    @Test
    fun `a folder is never extractable`() {
        assertTrue(Entry("a.zip", Entry.Kind.File).isExtractable)
        assertFalse(Entry("a.zip", Entry.Kind.Folder).isExtractable)
    }
}
