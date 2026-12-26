package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.FsError
import java.nio.ByteBuffer

/**
 * Refuses an archive once reading its list took more than [budget] bytes. Commons Compress keeps the whole list in
 * memory and has no limit of its own, so an archive made to have millions of entries would crash the app.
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
