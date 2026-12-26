package io.github.ctorres345.hemisphere.core.model

// What an archive holds is browsed as a volume of its own, whose id says where the archive is. So a path in it is a
// plain [FsPath], and everything that works with a folder on a volume works inside an archive too.

private const val ARCHIVE_VOLUME = "archive:"

/** The top folder of what the archive at this path holds. */
fun FsPath.insideArchive(): FsPath = FsPath.root(VolumeId(ARCHIVE_VOLUME + encode()))

/** The archive this volume is the inside of, or `null` for a real one. */
val VolumeId.archive: FsPath?
    get() =
        if (value.startsWith(ARCHIVE_VOLUME)) {
            (decodeFsPath(value.removePrefix(ARCHIVE_VOLUME)) as? FsResult.Ok)?.value
        } else {
            null
        }

/** The archive this path is inside of, or `null` outside of one. */
val FsPath.archive: FsPath? get() = volume.archive

/** The volume that holds the bytes: that of the archive for the inside of one. */
val VolumeId.storage: VolumeId get() = archive?.volume ?: this

/** The [VolumeId.storage] of the volume this path is on. */
val FsPath.storage: VolumeId get() = volume.storage

/** The folder to go up to: out of the archive from its top folder. A real volume's root is its own parent. */
fun FsPath.up(): FsPath = archive?.takeIf { segments.isEmpty() }?.parent() ?: parent()
