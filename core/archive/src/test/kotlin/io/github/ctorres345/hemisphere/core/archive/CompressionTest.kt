package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.tukaani.xz.LZMA2Options
import org.tukaani.xz.XZOutputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import java.util.zip.CRC32

class CompressionTest {
    private fun gzip(modified: Instant?): ByteArray {
        val parameters = GzipParameters().apply { if (modified != null) modificationInstant = modified }
        return ByteArrayOutputStream()
            .also { out -> GzipCompressorOutputStream(out, parameters).use { it.write(1) } }
            .toByteArray()
    }

    @Test
    fun `gzip tells when its file changed, if it was noted`() {
        fun modified(bytes: ByteArray) = Compression.Gzip.unpack(MemoryChannel(bytes)).use { it.modified }

        assertEquals(TIME, modified(gzip(Instant.ofEpochMilli(TIME)))?.toEpochMilli())
        assertNull(modified(gzip(null)))
    }

    @Test
    fun `an xz made with a dictionary too large for any device needs too much memory`() {
        val xz = pack(ArchiveType.Xz, ByteArray(100))
        val headerSize = (xz[BLOCK_AT] + 1) * 4
        val dictionary =
            (BLOCK_AT until BLOCK_AT + headerSize).first { xz[it] == LZMA2 && xz[it + 1] == 1.toByte() } + 2
        xz[dictionary] = 39
        val sum = CRC32().apply { update(xz, BLOCK_AT, headerSize - 4) }.value.toInt()
        ByteBuffer.wrap(xz).order(ByteOrder.LITTLE_ENDIAN).putInt(BLOCK_AT + headerSize - 4, sum)

        assertEquals(FsResult.Err(FsError.TooMuchMemory), TestArchives().open(ArchiveType.Xz, xz))
    }

    @Test
    fun `a gzip header with a name without end is refused at once, also in a later part`() {
        // The flag says that a name follows, which only a 0 would end.
        val endless = gzip(null).copyOf(10).also { it[3] = 8 } + ByteArray(16 * MIB) { 'n'.code.toByte() }

        for (bytes in listOf(endless, gzip(null) + endless)) {
            var read = 0L
            val result =
                TestArchives().open(ArchiveType.Gzip, bytes) {
                    object : SeekableSource by it {
                        override fun read(into: ByteBuffer): Int = it.read(into).also { count -> read += count }
                    }
                }

            assertEquals(FsResult.Err(FsError.Unsafe), result)
            assertTrue("$read", read < 4 * MIB)
        }
    }

    @Test
    fun `an xz of many parts that each take another large dictionary is refused`() {
        fun parts(vararg dictionaries: Int) =
            dictionaries.fold(ByteArray(0)) { parts, size ->
                val out = ByteArrayOutputStream()
                XZOutputStream(out, LZMA2Options().apply { dictSize = size }).use { it.write(1) }
                parts + out.toByteArray()
            }

        fun unpack(bytes: ByteArray) =
            Compression.Xz
                .unpack(MemoryChannel(bytes), maxDictionaries = 4L * MIB)
                .readBytes()
                .size

        val failure =
            assertThrows(FsErrorException::class.java) { unpack(parts(MIB, 2 * MIB, MIB, 2 * MIB)) }
        assertEquals(FsError.TooMuchMemory, failure.error)
        assertEquals(8, unpack(parts(*IntArray(8) { MIB })))
    }

    @Test
    fun `what 7-Zip makes at its best fits on a device with 256 MB for the app`() {
        val dictionary = 64 * 1024

        assertTrue(unpackingLimitKiB(256L * 1024 * 1024) > 2 * dictionary)
        assertTrue(unpackingLimitKiB(Long.MAX_VALUE) > 0)
    }

    private companion object {
        const val MIB = 1024 * 1024

        /** Where the first block starts, behind the start of the file. */
        const val BLOCK_AT = 12
        const val LZMA2: Byte = 0x21
    }
}
