package io.github.ctorres345.hemisphere.core.domain.details

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ChecksumsTest {
    private val checksums =
        Checksums(
            mapOf(
                ChecksumKind.Crc32 to "cbf43926",
                ChecksumKind.Md5 to "25f9e794323b453885f5181f1b624d0b",
            ),
        )

    @Test
    fun `any of the checksums can be compared with, whatever its capitals and spaces`() {
        assertEquals(ChecksumMatch.Same(ChecksumKind.Crc32), checksums.compareWith(" CBF4 3926\n"))
        assertEquals(
            ChecksumMatch.Same(ChecksumKind.Md5),
            checksums.compareWith("25F9E794 323B4538 85F5181F 1B624D0B"),
        )
    }

    @Test
    fun `another checksum, and a part of one, are different`() {
        assertEquals(ChecksumMatch.Different, checksums.compareWith("cbf43927"))
        assertEquals(ChecksumMatch.Different, checksums.compareWith("cbf4"))
    }

    @Test
    fun `nothing typed compares with nothing`() {
        assertNull(checksums.compareWith(""))
        assertNull(checksums.compareWith("  \n"))
    }
}
