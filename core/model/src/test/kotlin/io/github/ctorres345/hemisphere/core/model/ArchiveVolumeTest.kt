package io.github.ctorres345.hemisphere.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArchiveVolumeTest {
    private val archive = FsPath.root(VolumeId("card"), caseInsensitive = true).child("a|b").child("x%.zip")

    @Test
    fun `the inside of an archive says which archive it is, also after it was saved`() {
        val file = archive.insideArchive().child("dir").child("f")
        val saved = (decodeFsPath(file.encode()) as FsResult.Ok).value

        assertEquals(file, saved)
        assertEquals(archive, saved.archive)
        assertEquals(VolumeId("card"), saved.storage)
        assertEquals(listOf("dir", "f"), saved.segments)
        assertNull(archive.archive)
        assertEquals(VolumeId("card"), archive.storage)
    }

    @Test
    fun `up from the top of an archive is the folder it is in`() {
        assertEquals(archive.parent(), archive.insideArchive().up())
        assertEquals(archive.insideArchive(), archive.insideArchive().child("dir").up())
        assertEquals(archive.parent(), archive.up())
    }
}
