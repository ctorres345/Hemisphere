package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import java.nio.ByteBuffer
import java.util.concurrent.CancellationException
import kotlin.random.Random

/** Single packed files: gz, bz2 and xz. */
@RunWith(Parameterized::class)
class PackedFileFormatTest(
    private val type: ArchiveType,
) {
    private val content = Random(1).nextBytes(300_000)
    private val archives = TestArchives()

    @Test
    fun `it holds one file with the name it is given`() {
        val archive = archives.opened(type, pack(type, content))

        assertEquals(listOf(TestArchives.NAME), archive.paths())
        assertEquals(content.size.toLong(), archive.entry(listOf(TestArchives.NAME))?.size)
        repeat(2) { assertArrayEquals(content, archive.bytes(TestArchives.NAME)) }
        archive.close()
        assertFalse(archives.source.isOpen)
    }

    @Test
    fun `parts one behind the other are one file`() {
        val archive = archives.opened(type, pack(type, content) + pack(type, content))

        assertArrayEquals(content + content, archive.bytes(TestArchives.NAME))
    }

    @Test
    fun `what is not packed so, cut off or changed is damaged`() {
        val packed = pack(type, content)
        val changed = packed.copyOf().also { it[packed.size / 2]++ }

        for (bytes in listOf(content, ByteArray(0), packed.copyOf(packed.size - 9), changed)) {
            assertEquals(FsResult.Err(FsError.Damaged), archives.open(type, bytes))
            assertFalse(archives.source.isOpen)
        }
    }

    @Test
    fun `a bomb is given up before it is unpacked to its end`() {
        val part = pack(type, ByteArray(8 * MIB))
        // Damage at the end that nothing may come across.
        val bomb = part.repeated(400) + ByteArray(100) { 7 }

        assertEquals(FsResult.Err(FsError.Unsafe), archives.open(type, bomb))
        assertEquals(FsResult.Err(FsError.Unsafe), archives.open(type.ofTar(), bombTar()))
    }

    /** A tar whose first header promises 2 GiB. */
    private fun bombTar(): ByteArray {
        val header = tarOf(listOf(Item("a", ByteArray(1)))).copyOf(512)
        "20000000000".toByteArray().copyInto(header, SIZE_AT)
        " ".repeat(8).toByteArray().copyInto(header, SUM_AT)
        val sum = header.sumOf { it.toInt() and 0xFF }
        "%06o\u0000 ".format(sum).toByteArray().copyInto(header, SUM_AT)
        return pack(type, header + ByteArray(MIB))
    }

    private fun ArchiveType.ofTar() =
        when (this) {
            ArchiveType.Gzip -> ArchiveType.TarGzip
            ArchiveType.Bzip2 -> ArchiveType.TarBzip2
            else -> ArchiveType.TarXz
        }

    @Test
    fun `a stop ends the opening`() {
        assertThrows(CancellationException::class.java) {
            archives.open(type, pack(type, content)) {
                object : SeekableSource by it {
                    override fun read(into: ByteBuffer): Int = throw CancellationException("stopped")
                }
            }
        }
        assertFalse(archives.source.isOpen)
    }

    private companion object {
        const val MIB = 1024 * 1024
        const val SIZE_AT = 124
        const val SUM_AT = 148

        @JvmStatic
        @Parameterized.Parameters(name = "{0}")
        fun types() = listOf(ArchiveType.Gzip, ArchiveType.Bzip2, ArchiveType.Xz)
    }
}
