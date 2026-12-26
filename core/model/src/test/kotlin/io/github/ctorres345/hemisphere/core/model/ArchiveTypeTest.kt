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
    fun `a name that leaves no folder name is no archive`() {
        assertNull(ArchiveType.of(".zip"))
        assertNull(ArchiveType.of("...zip"))
        assertNull(ArchiveType.of(" .zip"))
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
