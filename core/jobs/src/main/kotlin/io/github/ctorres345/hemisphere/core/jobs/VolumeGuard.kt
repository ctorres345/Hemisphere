package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.copy.WalkPosition
import io.github.ctorres345.hemisphere.core.jobs.copy.unchangedSince
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.archive
import kotlinx.coroutines.flow.first

/** What is known of a job's volumes when it starts. */
internal class CardState(
    /** They were seen to stay mounted since the place the job is in was saved. */
    val stayed: Boolean,
    /** The check or the user said they are the same ones, and they have stayed since. */
    val proven: Boolean,
)

/**
 * Which jobs are known to be on the same cards as before. Only memory holds it: Android may kill the app
 * that has a file open on a pulled card before it can save anything, so after a restart no job is known
 * and every one is checked. Used under the queue's lock.
 */
internal class KnownCards {
    private val stayed = mutableSetOf<JobId>()
    private val proven = mutableSetOf<JobId>()

    fun queued(id: JobId) {
        stayed += id
    }

    /** The check or the user said it is the same card. With [movedOn], the place the job is in was saved since. */
    fun proven(
        id: JobId,
        movedOn: Boolean = false,
    ) {
        proven += id
        if (movedOn) stayed += id
    }

    fun forget(id: JobId) {
        stayed -= id
        proven -= id
    }

    fun stateOf(id: JobId) = CardState(stayed = id in stayed, proven = id in proven)
}

/**
 * Decides whether a job may run on the volumes that are mounted now (architecture §3 "Volume
 * identity"). A volume id alone is no proof: FAT serials repeat (a cloned card has the same one), and
 * a volume without a UUID is matched by its capacity.
 */
internal class VolumeGuard(
    private val volumes: VolumeRepository,
) {
    /**
     * Pauses the job with [VOLUME_GONE] when a volume it touches is out, or may have been out and the item
     * the job stopped in no longer looks as recorded. Unless the volumes are proven, the user is asked
     * ([JobPausedException.needsVolumeConfirmation]) when one that may have been out was matched by
     * capacity, or nothing shows that it is the same one. An unfinished case-only rename hides the user's
     * file, so it is let through first, before anything suspends: a pause could land there.
     *
     * Returns whether the job may append to the temp file it left. Not when its destination may
     * have been out: what was written since the last sync may never have reached that card, and only the
     * length could be checked, so the file starts over.
     */
    suspend fun check(
        request: JobRequest,
        cursor: JobCursor,
        card: CardState,
    ): Boolean {
        if (hidesFileUntilRenamed(request, cursor)) return true
        request.volumes.forEach { volumes.awaitVolume(it) }
        if (volumes.anyMissing(request.volumes)) pauseForVolume()
        val touched = volumes.observeVolumes().first().filter { it.id in request.volumes }
        val swappable = touched.filter { it.kind != Volume.Kind.Internal }.map { it.id }
        val match = if (card.stayed) Match.Same else compare(request, cursor) { it.volume in swappable }
        if (match == Match.Different) pauseForVolume()
        val known = card.stayed || card.proven
        if (!known && (match == Match.Unproven || touched.any { it.matchedByCapacity })) {
            throw JobPausedException(VOLUME_GONE, needsVolumeConfirmation = true)
        }
        return card.stayed || (cursor.tempPath ?: request.destination)?.volume !in swappable
    }

    private enum class Match { Same, Different, Unproven }

    private fun hidesFileUntilRenamed(
        request: JobRequest,
        cursor: JobCursor,
    ): Boolean = request.kind == JobKind.Rename && cursor.tempPath != null

    /**
     * Compares what is [onCard] with what the cursor of a copy or move recorded: `Different` without the
     * destination folder or with another source size or modified time; `Unproven` when only the temp file
     * is missing, which a pull can lose. A permanent delete records nothing and cannot be undone, so it is
     * `Unproven` too. Trash, restore, rename, and a copy or move that stopped between items record nothing either,
     * but destroy nothing: `Same`, on the volume id alone. An item inside an archive, as in an extraction, is not
     * looked at, as the archive is not opened here: the archive stands for it. `ArchiveProvider` checks what the
     * temp file already has.
     * What another app sent is on no card, so only the destination counts.
     */
    private suspend fun compare(
        request: JobRequest,
        cursor: JobCursor,
        onCard: (FsPath) -> Boolean,
    ): Match {
        if (request.kind.isPermanentDelete && request.roots.any(onCard)) return Match.Unproven
        val destination = request.copiesTo
        val position = WalkPosition.decode(cursor.currentItem)
        val source = position?.let { sourceAt(it, request) }
        val landed = destination?.let { entry(cursor, position, it) }
        return when {
            destination == null -> Match.Same
            onCard(destination) && entry(destination)?.kind != Entry.Kind.Folder -> Match.Different
            source == null -> Match.Same
            onCard(source) && !sourceAsRecorded(request, cursor, entry(source), landed) -> Match.Different
            onCard(destination) && !targetAsRecorded(cursor, landed) -> Match.Unproven
            else -> Match.Same
        }
    }

    private fun sourceAt(
        position: WalkPosition,
        request: JobRequest,
    ): FsPath? =
        if (request.kind == JobKind.Extract) {
            request.roots.first()
        } else {
            position.sourceIn(request)?.let { it.archive ?: it }
        }

    private val JobRequest.copiesTo: FsPath?
        get() = destination.takeIf { kind.writesCopies || kind == JobKind.Move }

    private suspend fun targetAsRecorded(
        cursor: JobCursor,
        landed: Entry?,
    ): Boolean {
        val temp = cursor.tempPath ?: return true
        return entry(temp) != null || (landed != null && landed.size == cursor.sourceSize)
    }

    private fun sourceAsRecorded(
        request: JobRequest,
        cursor: JobCursor,
        source: Entry?,
        landed: Entry?,
    ): Boolean =
        when {
            request.kind == JobKind.Receive -> {
                true
            }

            request.kind == JobKind.Extract || request.roots.any { it.archive != null } -> {
                source?.kind ==
                    Entry.Kind.File
            }

            else -> {
                source?.unchangedSince(cursor) ?: moveDeletedSource(request, cursor, landed)
            }
        }

    private fun moveDeletedSource(
        request: JobRequest,
        cursor: JobCursor,
        landed: Entry?,
    ): Boolean = request.kind == JobKind.Move && cursor.tempPath == null && landed != null

    private suspend fun entry(
        cursor: JobCursor,
        position: WalkPosition?,
        destination: FsPath,
    ): Entry? = position?.let { entry(cursor.target ?: it.targetIn(destination)) }

    private suspend fun entry(path: FsPath): Entry? {
        val provider: FileSystemProvider? = (volumes.providerFor(path.volume) as? FsResult.Ok)?.value
        return (provider?.stat(path) as? FsResult.Ok)?.value
    }
}
