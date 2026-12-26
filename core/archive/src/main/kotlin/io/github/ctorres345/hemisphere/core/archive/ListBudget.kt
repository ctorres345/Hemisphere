package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.FsError
import java.nio.ByteBuffer

/**
 * Refuses an archive once reading its list took more than [budget] bytes. The whole list is kept in memory, and
 * Commons Compress has no limit of its own, so an archive made to have millions of entries would crash the app.
 */
internal class ListBudget(
    private val source: SeekableSource,
    private var budget: Long,
) : SeekableSource by source {
    var isListRead = false

    override fun read(into: ByteBuffer): Int {
        val read = source.read(into)
        if (!isListRead) {
            budget -= read
            if (budget < 0) throw FsErrorException(FsError.Unsafe)
        }
        return read
    }
}

/**
 * How long an archive's list may be for an app that has [heap] bytes of memory. At worst (tiny names, or many empty
 * extra fields) a byte of the list takes about 20 in memory, and a third of the heap may go to it: about 40,000
 * files of a zip for 256 MB.
 */
internal fun maxListBytes(heap: Long): Long = minOf(heap / HEAP_SHARE / HEAP_PER_LIST_BYTE, MAX_LIST_BYTES)

private const val MAX_LIST_BYTES = 12L * 1024 * 1024
private const val HEAP_SHARE = 3
private const val HEAP_PER_LIST_BYTE = 20
