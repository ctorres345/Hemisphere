package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.testing.MemoryChannel
import io.github.ctorres345.hemisphere.core.model.ArchiveType
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsResult
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.apache.commons.compress.compressors.gzip.GzipParameters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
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
    fun `what 7-Zip makes at its best fits on a device with 256 MB for the app`() {
        val dictionary = 64 * 1024

        assertTrue(unpackingLimitKiB(256L * 1024 * 1024) > 2 * dictionary)
        assertTrue(unpackingLimitKiB(Long.MAX_VALUE) > 0)
    }

    private companion object {
        /** Where the first block starts, behind the start of the file. */
        const val BLOCK_AT = 12
        const val LZMA2: Byte = 0x21
    }
}
