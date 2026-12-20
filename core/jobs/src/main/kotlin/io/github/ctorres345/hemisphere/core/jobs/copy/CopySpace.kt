package io.github.ctorres345.hemisphere.core.jobs.copy

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.jobs.JobPausedException
import io.github.ctorres345.hemisphere.core.jobs.describe
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits

/**
 * One run's totals and space check (architecture §4 "Counting", "Space check"). The counting pass
 * and the walk go through the same items in the same order, each at its own pace, so an item is left
 * to do once the count has seen it and until the walk has settled it. An item the walk settles first
 * is never counted: a move may have deleted it before the count got there.
 *
 * Free space the volume cannot tell skips every check; the write's own `NoSpace` is the backstop.
 *
 * The counting pass calls only [counted] and [countEnded]; everything else is the walk's.
 *
 * A file whose name is taken at the destination needs no lasting room: its copy ends as a failure.
 *
 * [resumeAfter] is where the earlier run stopped. [freedRoots] are the roots a move copies inside the
 * destination's own volume: each of their files is deleted after its copy, so together they need no
 * room, and only the check of each file alone covers them.
 */
internal class CopySpace(
    private val target: FileSystemProvider,
    private val volume: VolumeId,
    private val limits: VolumeLimits,
    private val resumeAfter: WalkPosition?,
    private val freedRoots: Set<Int>,
) {
    private val lock = Any()
    private var countedUpTo: WalkPosition? = null
    private var settledUpTo = resumeAfter
    private var itemsLeft = 0L
    private var bytesLeft = 0L
    private var roomLeft = 0L
    private val needNoRoom = mutableSetOf<WalkPosition>()

    @Volatile private var countEnded = false
    private var adopted = false
    private var currentFileBytesOnDisk = 0L
    private var currentFileBytesCounted = 0L

    /** The counting pass found [item]. */
    fun counted(item: CountedItem) =
        synchronized(lock) {
            val position = item.position
            val settled = settledUpTo
            if (settled == null || position > settled) {
                countedUpTo = position
                if (!item.staysThere) needNoRoom += position
                addLeft(position, items = 1, bytes = item.bytes)
            }
        }

    fun countEnded() {
        countEnded = true
    }

    /** A file the counting pass sees with [bytes] starts, or goes on with [length] of it written. */
    fun fileStarted(
        length: Long,
        bytes: Long,
    ) {
        currentFileBytesOnDisk = length
        currentFileBytesCounted = bytes
    }

    fun wrote(bytes: Long) {
        currentFileBytesOnDisk += bytes
    }

    /**
     * The walk is done with the item at [position], which the counting pass sees with [bytes], copied
     * or not. Call it before a move deletes the source. A position settled before is ignored.
     */
    fun settled(
        position: WalkPosition,
        bytes: Long = 0,
    ) = synchronized(lock) {
        currentFileBytesOnDisk = 0
        val last = settledUpTo
        if (last == null || position > last) {
            settledUpTo = position
            if (countedUpTo?.let { position <= it } == true) addLeft(position, items = -1, bytes = -bytes)
            needNoRoom -= position
        }
    }

    /**
     * The walk could not make the destination of [folder] at [position]. Nothing inside it is copied,
     * so this returns [progress] with any totals it shows lowered to the folder as one failed item.
     * After `NoSpace` the folder is still to do, so nothing changes.
     */
    suspend fun folderFailed(
        error: FsError,
        progress: JobProgress,
        provider: FileSystemProvider,
        folder: FsPath,
        position: WalkPosition,
    ): JobProgress {
        if (error == FsError.NoSpace) return progress
        var items = 0L
        var bytes = 0L
        synchronized(lock) { settledUpTo = maxOf(settledUpTo ?: position, position) }
        SourceCounter(limits, resumeAfter) {
            settled(it.position, it.bytes)
            items++
            bytes += it.bytes
        }.inside(provider, folder, position)
        return progress.copy(
            itemsTotal = progress.itemsTotal?.let { it - items + 1 },
            bytesTotal = progress.bytesTotal?.minus(bytes),
        )
    }

    /** Whether [bytes] more fit on the volume, or it cannot tell. */
    suspend fun fits(bytes: Long): Boolean {
        val free = (target.freeSpace(volume) as? FsResult.Ok)?.value
        return free == null || bytes <= free
    }

    /**
     * Once, when the counting pass has ended: gives [publish] the [progress] with its totals, then
     * pauses the job when the bytes still to copy do not fit.
     */
    suspend fun whenCounted(
        progress: JobProgress,
        publish: suspend (JobProgress) -> Unit,
    ) {
        if (!countEnded || adopted) return
        adopted = true
        val done = minOf(currentFileBytesOnDisk, currentFileBytesCounted)
        publish(
            progress.copy(
                itemsTotal = progress.itemsDone + itemsLeft,
                bytesTotal = progress.bytesDone + (bytesLeft - done),
            ),
        )
        if (!fits(roomLeft - done)) pauseForSpace()
    }

    private fun addLeft(
        position: WalkPosition,
        items: Long,
        bytes: Long,
    ) {
        itemsLeft += items
        bytesLeft += bytes
        if (position.root !in freedRoots && position !in needNoRoom) roomLeft += bytes
    }
}

/** Pauses the running job because the destination is full. */
internal fun pauseForSpace(): Nothing = throw JobPausedException(describe(FsError.NoSpace))
