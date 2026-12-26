package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.model.FsError
import java.nio.ByteBuffer

/** A number of 7z: each leading 1 in the first byte stands for one more byte behind it. */
internal fun ByteBuffer.number(): Long {
    val first = get().toInt() and BYTE_MASK
    var value = 0L
    var mask = HIGHEST_BIT
    for (index in 0 until Long.SIZE_BYTES) {
        if (first and mask == 0) return value or ((first and (mask - 1)).toLong() shl Byte.SIZE_BITS * index)
        value = value or ((get().toLong() and BYTE_MASK.toLong()) shl Byte.SIZE_BITS * index)
        mask = mask shr 1
    }
    return value
}

internal fun ByteBuffer.passNumbers(count: Long) {
    times(count) { number() }
}

/** [count] may be any number the list claims: [block] reads on, so the end of the list stops it. */
internal inline fun times(
    count: Long,
    block: () -> Unit,
) {
    var left = count
    while (left-- > 0) block()
}

internal fun ByteBuffer.pass(count: Long) {
    if (count !in 0..remaining()) throw FsErrorException(FsError.Damaged)
    position(position() + count.toInt())
}

/** The next [count] bytes. */
internal fun ByteBuffer.passed(count: Long): ByteArray {
    if (count !in 0..remaining()) throw FsErrorException(FsError.Damaged)
    return ByteArray(count.toInt()).also(::get)
}

/** Commons Compress reads some lists that are written in other ways too, but no program makes those. */
internal fun ByteBuffer.expect(byte: Byte) {
    if (get() != byte) throw FsErrorException(FsError.Damaged)
}

private const val HIGHEST_BIT = 0x80
