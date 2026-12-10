package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class VolumeLimitsDetectionTest {
    @Test
    fun `vfat gets the FAT32 preset`() {
        assertEquals(VolumeLimits.FAT32, limitsForFileSystem("vfat"))
    }

    @Test
    fun `exFAT gets the FAT name rules and no size cap`() {
        for (type in listOf("exfat", "texfat", "sdfat")) {
            val limits = limitsForFileSystem(type)
            assertEquals(type, VolumeLimits.EXFAT, limits)
            assertNull(type, limits.maxFileSize)
        }
    }

    @Test
    fun `an unknown or other file system gets no preset`() {
        for (type in listOf(null, "", "ext4", "f2fs", "ntfs", "fuseblk")) {
            assertEquals("$type", VolumeLimits.NONE, limitsForFileSystem(type))
        }
    }

    @Test
    fun `the backing mount is found behind the FUSE view on Android 11+`() {
        val mounts =
            parseMountTable(
                listOf(
                    "/dev/block/vold/public:179,65 /mnt/media_rw/1234-ABCD vfat rw,dirsync 0 0",
                    "/dev/fuse /storage/1234-ABCD fuse rw,lazytime 0 0",
                ),
            )

        assertEquals("vfat", fileSystemFor(mounts, File("/storage/1234-ABCD"), "1234-ABCD"))
    }

    @Test
    fun `a direct mount at the volume path is read as it is`() {
        val mounts = parseMountTable(listOf("/dev/block/vold/public:8,1 /storage/5678-EF01 exfat rw 0 0"))

        assertEquals("exfat", fileSystemFor(mounts, File("/storage/5678-EF01"), "5678-EF01"))
    }

    @Test
    fun `a volume missing from the table, or only seen through FUSE, is unknown`() {
        val fuseOnly = parseMountTable(listOf("/dev/fuse /storage/1234-ABCD fuse rw 0 0"))

        assertNull(fileSystemFor(fuseOnly, File("/storage/1234-ABCD"), "1234-ABCD"))
        assertNull(fileSystemFor(emptyList(), File("/storage/1234-ABCD"), "1234-ABCD"))
        assertNull(fileSystemFor(fuseOnly, null, null))
    }

    @Test
    fun `escaped spaces in mount points are read back`() {
        val mounts = parseMountTable(listOf("/dev/sda1 /mnt/media_rw/My\\040Drive vfat rw 0 0", "broken"))

        assertEquals(listOf(MountEntry("/mnt/media_rw/My Drive", "vfat")), mounts)
    }
}
