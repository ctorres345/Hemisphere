package io.github.ctorres345.hemisphere.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
                "a.b.tar" to ArchiveType.Tar,
                "a.b.TAR.gz" to ArchiveType.TarGzip,
                "a.b.tgz" to ArchiveType.TarGzip,
                "a.b.tar.bz2" to ArchiveType.TarBzip2,
                "a.b.tbz2" to ArchiveType.TarBzip2,
                "a.b.tbz" to ArchiveType.TarBzip2,
                "a.b.tar.xz" to ArchiveType.TarXz,
                "a.b.txz" to ArchiveType.TarXz,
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
    fun `a folder is never extractable`() {
        assertTrue(Entry("a.zip", Entry.Kind.File).isExtractable)
        assertFalse(Entry("a.zip", Entry.Kind.Folder).isExtractable)
    }
}
