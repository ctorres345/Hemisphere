package io.github.ctorres345.hemisphere.core.archive

/**
 * Whether an archive of [archiveSize] bytes is made to grow into far more than it can really hold (a "zip bomb"):
 * its files share the same packed bytes, or it unpacks to over [MAX_RATIO] times its size and more than
 * [ALWAYS_FINE] bytes. The sizes are the list's own, which `CheckedStream` holds each file to. A large archive that
 * passes still has to fit: the job checks the free space, as a copy does.
 */
internal fun looksLikeABomb(
    entries: List<ArchiveEntry>,
    archiveSize: Long,
): Boolean {
    var packed = 0L
    var unpacked = 0L
    for (entry in entries) {
        packed = packed plusUpToMax (entry.packedSize ?: 0)
        unpacked = unpacked plusUpToMax entry.size
    }
    return packed > archiveSize || growsTooMuch(unpacked, archiveSize)
}

/** Whether [unpacked] bytes are more than an archive of [archiveSize] bytes can really hold. */
internal fun growsTooMuch(
    unpacked: Long,
    archiveSize: Long,
): Boolean = unpacked > ALWAYS_FINE && unpacked / archiveSize.coerceAtLeast(1) > MAX_RATIO

internal infix fun Long.plusUpToMax(more: Long): Long =
    if (this > Long.MAX_VALUE - more) Long.MAX_VALUE else this + more

/** Real files rarely pass 100, but a disk image that is mostly empty can. The most zip's usual way gives is 1032. */
private const val MAX_RATIO = 500L

/** A small archive of nearly nothing, such as blank memory cards, unpacks to this at most and does no harm. */
private const val ALWAYS_FINE = 1024L * 1024 * 1024
