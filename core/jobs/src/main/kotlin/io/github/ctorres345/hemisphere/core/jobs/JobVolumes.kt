package io.github.ctorres345.hemisphere.core.jobs

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.storage
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.buffer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeoutOrNull

/** The error of a job paused because its card is out. */
internal val VOLUME_GONE: String = describe(FsError.VolumeUnavailable)

/** Every volume this request reads or writes; that of an archive for what is inside it. */
internal val JobRequest.volumes: Set<VolumeId>
    get() = (roots + listOfNotNull(destination)).mapTo(mutableSetOf()) { it.storage }

/**
 * `false` for a volume that stays listed while it is away: a folder granted by hand whose card is out, and
 * internal storage while the app has no access to it. A card is listed only while it is in.
 */
internal val Volume.isReachable: Boolean
    get() = kind.removable || access != Volume.Access.NeedsGrant

/** Whether one of [ids] is not mounted now, by the volume list. Waits for a card that is not known yet at start. */
internal suspend fun VolumeRepository.anyMissing(ids: Set<VolumeId>): Boolean {
    ids.forEach { awaitVolume(it) }
    val unreachable = observeVolumes().first().filterNot { it.isReachable }.map { it.id }
    return ids.any {
        it in unreachable || providerFor(it) == FsResult.Err(FsError.VolumeUnavailable)
    }
}

/**
 * The volumes that went away with each new volume list, none for the first, which holds the cards mounted at
 * start. Kept until the collector
 * gets to them, so a card that is back (or swapped) by then still counts as removed.
 */
internal fun VolumeRepository.removals(): Flow<Set<VolumeId>> =
    flow {
        var before = emptySet<VolumeId>()
        observeSettledVolumes().collect { list ->
            val here = list.filter { it.isReachable }.mapTo(mutableSetOf()) { it.id }
            emit(before - here)
            before = here
        }
    }.buffer(Channel.UNLIMITED)

/**
 * Tells a pulled card from an item that failed on its own (architecture §4 "Volume removed"). Reads and
 * writes on a pulled card fail before the system reports it gone, so a runner asks here before it
 * records a failure: without that, every item left would be recorded as failed and skipped for good.
 */
internal class JobVolumes(
    private val volumes: VolumeRepository,
    request: JobRequest,
) {
    private val ids = request.volumes

    private var lastErrorWaitedFor: FsError? = null

    /**
     * Whether a volume of the job is gone: not mounted, or its root cannot be read any more. After an
     * I/O [error] on a removable volume it waits a moment for the system to report the removal.
     */
    suspend fun areGone(error: FsError? = null): Boolean =
        error !in unrelatedErrors &&
            (
                volumes.anyMissing(ids) || ids.any { rootUnreadable(it) } ||
                    (error is FsError.Io && error !== lastErrorWaitedFor && reportedGoneSoon(error))
            )

    /** Pauses the job when [areGone]. The saved cursor stays as it is, as if the app had been killed here. */
    suspend fun pauseIfGone(error: FsError? = null) {
        if (areGone(error)) pauseForVolume()
    }

    private suspend fun rootUnreadable(volume: VolumeId): Boolean {
        val provider = (volumes.providerFor(volume) as? FsResult.Ok)?.value ?: return false
        val root = provider.stat(FsPath.root(volume, idAddressed = provider.capabilities.idAddressed))
        return root is FsResult.Err && (root.error is FsError.Io || root.error in goneErrors)
    }

    private suspend fun reportedGoneSoon(error: FsError): Boolean {
        val removable =
            volumes
                .observeVolumes()
                .first()
                .filter { it.id in ids && it.kind != Volume.Kind.Internal }
                .map { it.id }
        if (removable.isEmpty()) return false
        val gone =
            withTimeoutOrNull(REMOVAL_REPORT_TIMEOUT_MS) {
                volumes.observeVolumes().first { list ->
                    val here = list.filter { it.isReachable }.map { it.id }
                    !here.containsAll(removable)
                }
            }
        if (gone == null) lastErrorWaitedFor = error
        return gone != null
    }

    private companion object {
        const val REMOVAL_REPORT_TIMEOUT_MS = 500L

        /** A volume that is out never answers these, so the item failed on its own. */
        val unrelatedErrors = setOf(FsError.AlreadyExists, FsError.NoSpace)
        val goneErrors = setOf(FsError.NotFound, FsError.VolumeUnavailable)
    }
}

/** What the queue needs to follow the cards its jobs touch. */
internal class QueueCards(
    val volumes: VolumeRepository,
    val leftovers: LeftoverTemps,
)

/** Pauses the running job because one of its volumes is out. */
internal fun pauseForVolume(): Nothing = throw JobPausedException(VOLUME_GONE)
