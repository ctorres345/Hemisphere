package io.github.ctorres345.hemisphere.core.archive

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/** [number] in the way of rar 5: 7 bits per byte, the lowest ones first. */
private fun numberOf(number: Long): ByteArray {
    val out = ByteArrayOutputStream()
    var left = number
    while (left > 0x7F) {
        out.write((left and 0x7F or 0x80).toInt())
        left = left ushr 7
    }
    out.write(left.toInt())
    return out.toByteArray()
}

private fun numbersOf(vararg numbers: Long) = numbers.fold(ByteArray(0)) { all, number -> all + numberOf(number) }

private fun int32Of(number: Long) = ByteArray(4) { (number ushr 8 * it).toByte() }

private fun sumOf(bytes: ByteArray) = CRC32().apply { update(bytes) }.value

private fun rarBlock(header: ByteArray): ByteArray {
    val sized = numberOf(header.size.toLong()) + header
    return int32Of(sumOf(sized)) + sized
}

/**
 * A file of a rar 5 that is not packed: [stored] bytes that the header calls [size] bytes long. [packing] is what it
 * says about how it is packed.
 */
internal fun rarFile(
    path: String,
    stored: ByteArray = ByteArray(0),
    size: Long = stored.size.toLong(),
    packing: Long = 0,
    extra: ByteArray = ByteArray(0),
): ByteArray {
    val isFolder = path.endsWith('/')
    val name = path.trimEnd('/').toByteArray()
    val flags = (if (isFolder) 1L else 0L) or 0x02 or 0x04
    val start = numbersOf(2, 0x01 or 0x02, extra.size.toLong(), stored.size.toLong(), flags, size, 0)
    val times = int32Of(TIME / 1000) + int32Of(sumOf(stored))
    return rarBlock(start + times + numbersOf(packing, 1, name.size.toLong()) + name + extra) + stored
}

/** One part, without any bytes, of the empty file at [path]. */
internal fun rarPart(
    path: String,
    isLater: Boolean,
    goesOn: Boolean,
): ByteArray {
    val name = path.toByteArray()
    val parts = (if (isLater) 0x08L else 0) or (if (goesOn) 0x10L else 0)
    return rarBlock(numbersOf(2, parts or 0x02, 0, 0, 0, 0, 0, 1, name.size.toLong()) + name)
}

/** Says that a file is a link to [target]. */
internal fun rarLink(target: String): ByteArray {
    val name = target.toByteArray()
    val record = numbersOf(5, 1, 0, name.size.toLong()) + name
    return numberOf(record.size.toLong()) + record
}

/** A rar 5 with [files] in it, as [rarFile] makes them. Its programs are not free, so the tests write their own. */
internal fun rarWith(vararg files: ByteArray): ByteArray {
    val signature = byteArrayOf(0x52, 0x61, 0x72, 0x21, 0x1A, 0x07, 0x01, 0x00)
    val end = rarBlock(numbersOf(5, 0, 0))
    return signature + rarBlock(numbersOf(1, 0, 0)) + files.fold(ByteArray(0)) { all, file -> all + file } + end
}

internal fun rarOf(items: List<Item>): ByteArray =
    rarWith(
        *items
            .map { item -> rarFile(item.path, item.bytes, extra = item.target?.let(::rarLink) ?: ByteArray(0)) }
            .toTypedArray(),
    )

/** This rar 4 with the byte at [offset] of its first file's header set to [value], and its checksum made right. */
internal fun ByteArray.withRar4Header(
    offset: Int,
    value: Int,
): ByteArray {
    val rar = copyOf()
    // Behind the signature (7 bytes) and the first block (13 bytes).
    val start = 20
    val size = (rar[start + 5].toInt() and 0xFF) or (rar[start + 6].toInt() and 0xFF shl 8)
    rar[start + offset] = value.toByte()
    val sum = sumOf(rar.copyOfRange(start + 2, start + size))
    rar[start] = sum.toByte()
    rar[start + 1] = (sum ushr 8).toByte()
    return rar
}
