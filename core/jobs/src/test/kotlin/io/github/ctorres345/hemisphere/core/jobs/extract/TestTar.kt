package io.github.ctorres345.hemisphere.core.jobs.extract

import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.util.zip.GZIPOutputStream

/** A `tar.gz` with [files], by their paths, in this order. Their date is [modified], in milliseconds. */
internal fun tarGzipOf(
    vararg files: Pair<String, ByteArray>,
    modified: Long = 0,
): ByteArray {
    val out = ByteArrayOutputStream()
    GZIPOutputStream(out).use { packed ->
        files.forEach { (path, bytes) -> packed.writeTarFile(path, bytes, modified) }
        packed.write(ByteArray(2 * TAR_BLOCK))
    }
    return out.toByteArray()
}

private fun OutputStream.writeTarFile(
    path: String,
    bytes: ByteArray,
    modified: Long,
) {
    val header = ByteArray(TAR_BLOCK)

    fun put(
        text: String,
        at: Int,
    ) = text.toByteArray().copyInto(header, at)
    put(path, 0)
    put("%011o".format(bytes.size), 124)
    put("%011o".format(modified / 1000), 136)
    put("0", 156)
    put(" ".repeat(8), 148)
    put("%06o\u0000 ".format(header.sumOf { it.toInt() }), 148)
    write(header)
    write(bytes.copyOf((bytes.size + TAR_BLOCK - 1) / TAR_BLOCK * TAR_BLOCK))
}

private const val TAR_BLOCK = 512
