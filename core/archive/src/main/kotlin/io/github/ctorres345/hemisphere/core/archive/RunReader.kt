package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.ScratchSpace
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.fs.writeAll
import io.github.ctorres345.hemisphere.core.model.FsError
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel

/** Unpacks files that are packed in runs, one file behind the other. */
internal interface FileRuns : Closeable {
    /** The files of each run in their order. A file without bytes may be in none. */
    val runs: List<List<ArchiveEntry>>

    /**
     * The bytes of [file], good until the next call. It takes no longer than the file itself when [file] comes right
     * behind the one opened before; else its run is unpacked again from the start.
     */
    fun open(file: ArchiveEntry): InputStream
}

/**
 * Reads files packed in runs (a solid 7z, a packed tar) in any order without unpacking a run again for each: files
 * it comes by that are wanted later are kept in [scratch]. When that has no room it still works, only slower.
 */
internal class RunReader(
    override val entries: List<ArchiveEntry>,
    private val files: FileRuns,
    scratch: ScratchSpace,
    maxAgain: Long = MAX_AGAIN,
) : ArchiveReader {
    private class Place(
        val run: Int,
        val index: Int,
    )

    private val places =
        files.runs
            .flatMapIndexed { run, files -> files.mapIndexed { index, file -> file to Place(run, index) } }
            .toMap()

    private val size = entries.fold(0L) { sum, file -> sum plusUpToMax file.size }

    /** The files may be going to the same storage, so what those still to come need is left free. */
    private val kept = KeptFiles(scratch, leaveFree = size)
    private val toCome = entries.toHashSet()
    private var last: ArchiveEntry? = null
    private var againLeft = maxOf(maxAgain, size.coerceAtMost(Long.MAX_VALUE / AGAIN_TIMES) * AGAIN_TIMES)
    private var run = 0
    private var next = 0

    override fun read(
        entry: ArchiveEntry,
        isWantedLater: (ArchiveEntry) -> Boolean,
    ): InputStream {
        last?.let { if (toCome.remove(it)) kept.leaveFree -= it.size }
        last = entry
        val place = places[entry]
        return if (place == null) {
            ByteArrayInputStream(ByteArray(0))
        } else {
            kept.open(entry) ?: unpack(entry, place, isWantedLater)
        }
    }

    private fun unpack(
        entry: ArchiveEntry,
        place: Place,
        isWantedLater: (ArchiveEntry) -> Boolean,
    ): InputStream {
        if (place.run != run && next > 0) finishRun(isWantedLater)
        if (place.run != run || place.index < next) {
            if (place.index > 0) unpackAgain(files.runs[place.run].subList(0, place.index))
            run = place.run
            next = 0
        }
        while (next < place.index) {
            val passed = files.runs[run][next++]
            if (isWantedLater(passed)) keep(passed, isWantedLater)
        }
        next++
        return files.open(entry)
    }

    /**
     * Counts [passed], which are unpacked only to get behind them. Files in the opposite order would take hours that
     * way, which only happens when there is no room to keep them.
     */
    private fun unpackAgain(passed: List<ArchiveEntry>) {
        passed.forEach { againLeft -= it.size plusUpToMax COST_PER_FILE }
        if (againLeft < 0) throw FsErrorException(FsError.InternalStorageFull)
    }

    /** Keeps what is still wanted of the run that is left, or coming back to it would unpack it all again. */
    private fun finishRun(isWantedLater: (ArchiveEntry) -> Boolean) {
        val rest =
            files.runs
                .getOrNull(run)
                ?.let { it.subList(next, it.size) }
                .orEmpty()
        for (file in rest.filter(isWantedLater)) {
            if (!keep(file, isWantedLater)) return
        }
    }

    private fun keep(
        file: ArchiveEntry,
        isWantedLater: (ArchiveEntry) -> Boolean,
    ): Boolean = file in kept || kept.keep(file, isWantedLater) { files.open(file) }

    override fun close() = kept.use { files.close() }

    private companion object {
        const val MAX_AGAIN = 1024L * 1024 * 1024
        const val AGAIN_TIMES = 4
        const val COST_PER_FILE = 512L
    }
}

/** Unpacked files in one file of [scratch], which leaves [leaveFree] bytes of it free. */
private class KeptFiles(
    private val scratch: ScratchSpace,
    var leaveFree: Long,
) : Closeable {
    private var opened: SeekableByteChannel? = null
    private val starts = HashMap<ArchiveEntry, Long>()
    private var end = 0L

    operator fun contains(file: ArchiveEntry): Boolean = file in starts

    /** The bytes of [file], or `null` when it is not kept. */
    fun open(file: ArchiveEntry): InputStream? =
        starts[file]?.let { start -> opened?.let { PartStream(MarkedSource(it), start, start + file.size) } }

    /**
     * Keeps [file], whose bytes [bytes] opens, when it fits and is whole; `false` when not. Then whoever asks for the
     * file unpacks it, and hears what is wrong with it.
     */
    fun keep(
        file: ArchiveEntry,
        isWantedLater: (ArchiveEntry) -> Boolean,
        bytes: () -> InputStream,
    ): Boolean =
        try {
            val fits = fits(file) || (dropRead(isWantedLater) && fits(file))
            if (fits) write(file, bytes)
            fits
        } catch (
            @Suppress("SwallowedException") e: IOException, // the scratch space or the archive: not kept either way
        ) {
            false
        }

    private fun fits(file: ArchiveEntry): Boolean = file.size <= scratch.free() - leaveFree

    /** Makes room when all that is kept was read. */
    private fun dropRead(isWantedLater: (ArchiveEntry) -> Boolean): Boolean {
        val isDropped = starts.isNotEmpty() && starts.keys.none(isWantedLater)
        if (isDropped) {
            starts.clear()
            end = 0
            opened?.truncate(0)
        }
        return isDropped
    }

    private fun write(
        file: ArchiveEntry,
        bytes: () -> InputStream,
    ) {
        val channel = opened ?: scratch.create().also { opened = it }
        val part = ByteArray(COPY_PART)
        // Whatever an earlier file that broke off left behind is written over.
        channel.position(end)
        CheckedStream(file, bytes).use {
            while (true) {
                val read = it.read(part)
                if (read < 0) break
                channel.writeAll(ByteBuffer.wrap(part, 0, read))
            }
        }
        starts[file] = end
        end += file.size
    }

    override fun close() {
        opened?.close()
    }
}

internal class PartStream(
    private val source: SeekableSource,
    private var position: Long,
    private val end: Long,
) : InputStream() {
    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and BYTE_MASK
    }

    override fun read(
        bytes: ByteArray,
        offset: Int,
        length: Int,
    ): Int =
        when {
            length == 0 -> {
                0
            }

            position >= end -> {
                -1
            }

            else -> {
                val count = minOf(length.toLong(), end - position).toInt()
                source.position(position).read(ByteBuffer.wrap(bytes, offset, count)).also {
                    if (it >
                        0
                    ) {
                        position += it
                    }
                }
            }
        }
}
