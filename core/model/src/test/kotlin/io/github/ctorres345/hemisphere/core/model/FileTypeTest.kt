package io.github.ctorres345.hemisphere.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class FileTypeTest {
    private fun typeOf(
        name: String,
        kind: Entry.Kind = Entry.Kind.File,
    ) = Entry(name, kind).fileType

    @Test
    fun `each type is known by its extension`() {
        val expected =
            mapOf(
                "beach.jpg" to FileType.Image,
                "trailer.mkv" to FileType.Video,
                "theme.flac" to FileType.Audio,
                "backup.tar.gz" to FileType.Archive,
                "emulator.apk" to FileType.Apk,
                "Twin Hemispheres (USA).gba" to FileType.Rom,
                "disc.iso" to FileType.Rom,
                "manual.pdf" to FileType.Document,
                "settings.json" to FileType.Code,
                "memory.sav" to FileType.Other,
            )
        assertEquals(expected, expected.mapValues { (name, _) -> typeOf(name) })
    }

    @Test
    fun `the case of an extension does not matter`() = assertEquals(FileType.Image, typeOf("PHOTO.JPG"))

    @Test
    fun `a name without an extension is another file`() {
        listOf("zip", "README", "ends.", "").forEach { assertEquals(it, FileType.Other, typeOf(it)) }
    }

    @Test
    fun `a folder is a folder whatever its name`() = assertEquals(FileType.Folder, typeOf("old.zip", Entry.Kind.Folder))
}
