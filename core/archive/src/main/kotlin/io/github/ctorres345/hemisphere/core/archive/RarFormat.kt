package io.github.ctorres345.hemisphere.core.archive

import io.github.ctorres345.hemisphere.core.fs.FsErrorException
import io.github.ctorres345.hemisphere.core.fs.ScratchSpace
import io.github.ctorres345.hemisphere.core.fs.SeekableSource
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/**
 * Rar 4 and 5, also in parts, which then come as one source ([joined]). [RarList] finds out what it holds, and
 * libarchive unpacks the files ([RarUnpacker]). In a solid rar each file needs those before it, so they are read in
 * runs.
 */
internal class RarFormat(
    private val scratch: ScratchSpace,
    private val largestSize: () -> Long = { RarUnpacker.largestSize() },
) : ArchiveFormat {
    override fun open(
        source: SeekableSource,
        name: String,
        password: ArchivePassword?,
    ): ArchiveReader {
        val limited = ListBudget(BufferedSource(source, HEADERS), maxListBytes(Runtime.getRuntime().maxMemory()))
        val items = RarList(limited, source.size()).read()
        val isUnsupported = items.any { it.hasBytes && (it.packing.isUnsupported || it.isTooLarge) }
        if (items.any { it.entry.isLocked }) lockedRar()
        if (isUnsupported) throw FsErrorException(FsError.Unsupported)
        return RunReader(items.map { it.entry }, RarRuns(items, source), scratch)
    }

    private val RarItem.isTooLarge
        get() = packing is Rar5Packing && maxOf(entry.size, packed.sumOf { it.length }) > largestSize()
}

/** A run starts at each file that needs none before it: every file, when the rar is not solid. */
private class RarRuns(
    items: List<RarItem>,
    private val source: SeekableSource,
) : FileRuns {
    private class Run {
        val items = mutableListOf<RarItem>()

        /** Why unpacking it stopped, and at which of its files. The ones from there on cannot be read either. */
        var failure: IOException? = null
        var failedAt = 0
    }

    private class Place(
        val run: Run,
        val index: Int,
    )

    private val places = HashMap<ArchiveEntry, Place>()
    override val runs: List<List<ArchiveEntry>>
    private val buffer = ByteBuffer.allocateDirect(BUFFER)
    private var unpacker: RarUnpacker? = null
    private var run: Run? = null

    init {
        val all = mutableListOf<Run>()
        for (item in items.filter { it.hasBytes }) {
            if (!item.packing.isSolid || all.isEmpty()) all += Run()
            val run = all.last()
            places[item.entry] = Place(run, run.items.size)
            run.items += item
        }
        runs =
            all.mapNotNull { run ->
                run.items
                    .map { it.entry }
                    .filter { it.kind == ArchiveEntry.Kind.File && it.size > 0 }
                    .ifEmpty { null }
            }
    }

    override fun open(file: ArchiveEntry): InputStream {
        val place = places.getValue(file)
        noteFailure()
        place.run.failure?.let { if (place.index >= place.run.failedAt) throw it }
        val current =
            unpacker?.takeIf { run === place.run && it.passed <= place.index && !it.isBroken } ?: startOf(place.run)
        while (current.passed < place.index) current.next()
        val size =
            current.next(
                place.run.items[place.index]
                    .packing.blake2,
            )
        if (size != file.size) throw IOException("The list and the file do not have the same size")
        return current.content()
    }

    /** Or each file behind the damage would be unpacked up to there again, which takes hours in a large archive. */
    private fun noteFailure() {
        val stopped = unpacker ?: return
        run?.failure = stopped.failure ?: return
        run?.failedAt = stopped.passed
    }

    private fun startOf(next: Run): RarUnpacker {
        unpacker?.close()
        unpacker = null
        return RarUnpacker(RarInput(source, next.items, buffer)).also {
            unpacker = it
            run = next
        }
    }

    override fun close() {
        source.use { unpacker?.close() }
    }
}

/** The list is spread over the whole archive, a short header before each file, so reading far ahead is wasted. */
private const val HEADERS = 4 * 1024
private const val BUFFER = 64 * 1024
