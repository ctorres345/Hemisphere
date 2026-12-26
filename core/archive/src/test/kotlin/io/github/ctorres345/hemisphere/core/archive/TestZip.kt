package io.github.ctorres345.hemisphere.core.archive

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import java.io.ByteArrayOutputStream

/** A zip built in memory. */
internal fun zipOf(build: ZipArchiveOutputStream.() -> Unit): ByteArray =
    ByteArrayOutputStream().also { out -> ZipArchiveOutputStream(out).use(build) }.toByteArray()

internal fun ZipArchiveOutputStream.add(
    path: String,
    bytes: ByteArray = ByteArray(0),
    edit: ZipArchiveEntry.() -> Unit = {},
) {
    putArchiveEntry(ZipArchiveEntry(path).apply { size = bytes.size.toLong() }.apply(edit))
    write(bytes)
    closeArchiveEntry()
}

/** Where [part] first is in these bytes, from [from] on. */
internal fun ByteArray.indexOf(
    part: ByteArray,
    from: Int = 0,
): Int = (from..size - part.size).first { at -> part.indices.all { this[at + it] == part[it] } }

/** The start of the first record of the list at the zip's end. */
internal fun ByteArray.listStart(): Int = indexOf(byteArrayOf(0x50, 0x4b, 1, 2))

/** Writes [value] as the four bytes at [at], lowest first, as zip does. */
internal fun ByteArray.putInt(
    at: Int,
    value: Long,
) {
    repeat(Int.SIZE_BYTES) { this[at + it] = (value shr (it * Byte.SIZE_BITS)).toByte() }
}
