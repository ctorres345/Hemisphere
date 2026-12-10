package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.flow.Flow
import java.io.File
import java.util.UUID

/**
 * One removable volume (SD card, USB OTG drive) as the system reports it, before it gets a
 * [io.github.ctorres345.hemisphere.core.model.VolumeId]. Plain data, so the repository's logic runs
 * in JVM tests.
 */
internal data class MountedVolume(
    /** The file-system UUID (`StorageVolume.getUuid()`), or `null` when the system has none. */
    val uuid: String?,
    val label: String,
    val kind: Volume.Kind,
    /** The volume root, or `null` when the system gives no path. */
    val path: File?,
    /** The file-system type from the mount table (`vfat`, `exfat`, ...), or `null` when unknown. */
    val fileSystem: String?,
    /** Total size in bytes, used to recognize a volume that has no UUID. */
    val capacityBytes: Long,
)

/** The removable volumes mounted now: emits the current list on collect, then again on each mount or unmount. */
internal fun interface VolumeSource {
    fun mounted(): Flow<List<MountedVolume>>
}

/** Which provider owns a removable volume (the table in architecture §3). */
internal enum class ProviderChoice {
    /** Direct file access through [LocalProvider]. */
    Local,

    /** Android 8 to 10: read by path, write through a SAF grant (HEM-42). Not built yet. */
    LegacyRemovable,

    /** `SafProvider` through a volume-root grant (HEM-41). Not built yet. */
    Saf,
}

/**
 * Picks the provider for a removable volume. On Android 11+ ([sdkInt] 30 and up) Local needs a
 * path that is both [readable] and [writable], else SAF: the probe decides, not the path's
 * existence. On Android 8 to 10 a readable path is enough for `LegacyRemovableProvider`, whose
 * writes go through SAF; an unreadable one gets SAF.
 */
internal fun chooseProvider(
    readable: Boolean,
    writable: Boolean,
    sdkInt: Int,
): ProviderChoice =
    when {
        sdkInt >= ANDROID_11 -> if (readable && writable) ProviderChoice.Local else ProviderChoice.Saf
        readable -> ProviderChoice.LegacyRemovable
        else -> ProviderChoice.Saf
    }

private const val ANDROID_11 = 30

/**
 * The limits for a volume whose mount table names [fileSystem]. `vfat` is FAT32 with its 4 GiB cap.
 * exFAT has no size cap but keeps the FAT name rules. Samsung's `sdfat` serves both FAT32 and
 * exFAT, so it gets the name rules and no size cap. Anything else, `null` included, gets no preset:
 * a wrong FAT32 guess would block a real 5 GB copy to an ext4 card, and the write's own
 * `FileTooLarge` (`EFBIG`) is the backstop.
 */
internal fun limitsForFileSystem(fileSystem: String?): VolumeLimits =
    when (fileSystem?.lowercase()) {
        "vfat", "msdos", "fat", "fat32" -> VolumeLimits.FAT32
        "exfat", "texfat", "sdfat" -> VolumeLimits.EXFAT
        else -> VolumeLimits.NONE
    }

/** Whether the app can list a volume root, and whether it can also create and delete a file there. */
internal interface VolumeProbe {
    fun readable(root: File): Boolean

    fun writable(root: File): Boolean
}

/**
 * Probes by path. The probe file uses the hidden `.hemisphere-part-` prefix, so if a crash leaves
 * it behind, listings hide it.
 */
internal object FileVolumeProbe : VolumeProbe {
    override fun readable(root: File): Boolean = runCatching { root.list() != null }.getOrDefault(false)

    override fun writable(root: File): Boolean {
        val probe = File(root, ".hemisphere-part-probe-${UUID.randomUUID()}")
        return try {
            runCatching { probe.createNewFile() && probe.delete() }.getOrDefault(false)
        } finally {
            if (probe.exists()) probe.delete()
        }
    }
}
