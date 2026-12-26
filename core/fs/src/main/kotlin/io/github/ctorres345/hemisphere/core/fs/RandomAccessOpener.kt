package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.andThen
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import javax.inject.Inject

/** Opens files to read in any order, also where the storage cannot seek: from a copy in [scratch]. */
class RandomAccessOpener
    @Inject
    constructor(
        private val scratch: ScratchSpace,
    ) {
        /**
         * The content of the file at [path] on [provider]; the caller closes it, and a copy goes with that.
         * `InternalStorageFull` when a copy does not fit. Copying blocks for as long as it takes to read the file:
         * [ensureActive] runs before every part and ends it by throwing.
         */
        suspend fun open(
            provider: FileSystemProvider,
            path: FsPath,
            ensureActive: () -> Unit,
        ): FsResult<SeekableSource> {
            val opened = provider.openRandomAccess(path)
            if (opened != FsResult.Err(FsError.Unsupported)) return opened
            return provider.stat(path).andThen { entry ->
                if ((entry.size ?: 0) > scratch.free()) {
                    FsResult.Err(FsError.InternalStorageFull)
                } else {
                    provider.openRead(path).andThen { source -> source.use { copyOf(it, ensureActive) } }
                }
            }
        }

        private fun copyOf(
            source: Source,
            ensureActive: () -> Unit,
        ): FsResult<SeekableSource> {
            val copied =
                catching {
                    val copy = scratch.create()
                    var isWhole = false
                    try {
                        copy.fill(source, ensureActive)
                        isWhole = true
                    } finally {
                        if (!isWhole) copy.close()
                    }
                    copy.position(0)
                }
            return copied.orInternalStorageFull()
        }

        private fun SeekableByteChannel.fill(
            source: Source,
            ensureActive: () -> Unit,
        ) {
            source.forEachPart(ensureActive) { part, count -> writeAll(ByteBuffer.wrap(part, 0, count)) }
        }
    }

private const val PART = 64 * 1024

/** Reads this to its end: [use] gets each part and how many bytes of it count. [ensureActive] ends it by throwing. */
internal inline fun Source.forEachPart(
    ensureActive: () -> Unit,
    use: (ByteArray, Int) -> Unit,
) {
    val part = ByteArray(PART)
    while (true) {
        ensureActive()
        val read = read(part)
        if (read < 0) return
        use(part, read)
    }
}

/** This result of a copy to internal storage. Reading never runs out of space, so without room it was the copy. */
internal fun <T> FsResult<T>.orInternalStorageFull(): FsResult<T> =
    if (this == FsResult.Err(FsError.NoSpace)) FsResult.Err(FsError.InternalStorageFull) else this

/** Writes all of [bytes]: one `write` may take only some of them. */
fun SeekableByteChannel.writeAll(bytes: ByteBuffer) {
    while (bytes.hasRemaining()) write(bytes)
}
