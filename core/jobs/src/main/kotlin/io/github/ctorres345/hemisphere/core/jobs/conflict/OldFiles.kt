package io.github.ctorres345.hemisphere.core.jobs.conflict

import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.RecordType
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashFolder
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashMover
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.jobs.trash.isNotFound
import io.github.ctorres345.hemisphere.core.jobs.trash.randomId
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.asConflictSide
import java.time.LocalDateTime
import javax.inject.Inject

/**
 * Removes the file a Replace answer gives up (architecture §4 "Replace"): to Trash, or for good only on
 * a volume without Trash and only when the user was told so. Each removal is claimed in the job's cursor
 * before it starts, so a run that died in the middle is settled and recorded by the next one, or by the
 * cancel that follows.
 */
internal class OldFiles
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val locks: VolumeLocks,
        private val support: TrashSupport,
        database: StateDatabase,
    ) {
        private val mover = TrashMover(database.trash(), LocalDateTime::now, ::randomId)

        /** What became of the old file. */
        sealed interface Removal {
            /** It is gone: [record] says where to. */
            data class Removed(
                val record: JobRecord,
            ) : Removal

            /** Nothing has the name any more, and this job did not remove it. */
            data object NothingThere : Removal

            /** Another entry has the name than the one the user agreed to replace; it was left alone. */
            data object Changed : Removal

            data class Failed(
                val error: FsError,
            ) : Removal
        }

        /** The volume's Trash folder, made if missing; `null` when a Replace there deletes for good. */
        suspend fun trashOn(volume: VolumeId): TrashFolder? = support.folderFor(volume)

        /**
         * Removes the old file of [asked], if it still is the one the user saw, going on from [place], the
         * item's saved place. [save] saves the claim before anything changes, then the record with the mark
         * that the file is gone, so a run that dies in between shows both steps. Returns what became of the
         * file, with the place as last saved.
         */
        suspend fun replace(
            provider: FileSystemProvider,
            asked: ConflictDetails,
            place: JobCursor,
            save: suspend (JobCursor, List<JobRecord>) -> Unit,
        ): Pair<Removal, JobCursor> {
            if (place.replaced) return Removal.NothingThere to place
            var saved = place
            val removal =
                remove(provider, asked, place.replacing) { claim ->
                    saved = saved.copy(replacing = claim)
                    save(saved, emptyList())
                }
            if (removal is Removal.Removed) {
                saved = saved.copy(replaced = true)
                save(saved, listOf(removal.record))
            }
            return removal to saved
        }

        private suspend fun remove(
            provider: FileSystemProvider,
            asked: ConflictDetails,
            started: String?,
            claim: suspend (String) -> Unit,
        ): Removal {
            val old = asked.target
            val trash = trashOn(old.volume)
            return locks.withVolumes(setOf(old.volume)) {
                val earlier = started?.let { settle(provider, trash, old, it) }
                val now = if (earlier == null) provider.stat(old) else null
                when {
                    earlier != null -> {
                        earlier
                    }

                    now is FsResult.Err -> {
                        if (provider.surelyGone(old)) Removal.NothingThere else Removal.Failed(now.error.orVolumeGone())
                    }

                    (now as FsResult.Ok).value.asConflictSide().let { asked.existing?.matches(it) } != true -> {
                        Removal.Changed
                    }

                    trash != null -> {
                        removed(old, mover.trash(trash, old, claim))
                    }

                    // HEM-48: Trash was there when the user was asked, so they never agreed to lose the file.
                    !asked.permanent -> {
                        Removal.Failed(FsError.Unsupported)
                    }

                    else -> {
                        claim(JobCursor.PERMANENT)
                        when (val deleted = provider.delete(old)) {
                            is FsResult.Ok -> Removal.Removed(record(old, null))
                            is FsResult.Err -> Removal.Failed(deleted.error)
                        }
                    }
                }
            }
        }

        /**
         * The records a cancelled job's unfinished Replace still owes: the removal itself, when the run
         * died before saving it, and that the new file never took the name. Call it once the cancelled
         * item's own cleanup is done.
         */
        suspend fun unfinished(cursor: JobCursor): List<JobRecord> {
            val old = cursor.target
            val claim = cursor.replacing
            val provider = old?.let { (volumes.providerFor(it.volume) as? FsResult.Ok)?.value }
            return when {
                old == null || claim == null -> emptyList()
                provider == null -> listOf(JobRecord(RecordType.Failure, old, UNSETTLED))
                else -> unfinished(provider, old, claim, cursor.replaced)
            }
        }

        private suspend fun unfinished(
            provider: FileSystemProvider,
            old: FsPath,
            claim: String,
            replaced: Boolean,
        ): List<JobRecord> {
            val removal =
                if (replaced) {
                    null
                } else {
                    val trash = support.existingFor(old.volume)
                    locks.withVolumes(setOf(old.volume)) { settle(provider, trash, old, claim) }
                }
            val record = (removal as? Removal.Removed)?.record
            val gone = replaced || record != null
            val problem =
                when {
                    removal is Removal.Failed -> UNSETTLED
                    !gone || provider.stat(old) is FsResult.Ok -> null
                    claim == JobCursor.PERMANENT -> LOST
                    else -> IN_TRASH
                }
            return listOfNotNull(record, problem?.let { JobRecord(RecordType.Failure, old, it) })
        }

        /** Whether the removal an earlier run claimed happened; `null` when it did not, so it starts again. */
        private suspend fun settle(
            provider: FileSystemProvider,
            trash: TrashFolder?,
            old: FsPath,
            claim: String,
        ): Removal? =
            when {
                claim == JobCursor.PERMANENT -> {
                    when {
                        provider.surelyGone(old) -> Removal.Removed(record(old, null))
                        provider.stat(old) is FsResult.Ok -> null
                        else -> Removal.Failed(FsError.VolumeUnavailable)
                    }
                }

                trash == null -> {
                    Removal.Failed(FsError.VolumeUnavailable)
                }

                else -> {
                    mover.settle(trash, claim, old)?.let { removed(old, it) }
                }
            }

        private fun FsError.orVolumeGone(): FsError = if (this == FsError.NotFound) FsError.VolumeUnavailable else this

        private fun removed(
            old: FsPath,
            trashed: FsResult<String>,
        ): Removal =
            when (trashed) {
                is FsResult.Ok -> Removal.Removed(record(old, trashed.value))
                is FsResult.Err -> Removal.Failed(trashed.error)
            }

        private fun record(
            old: FsPath,
            trashId: String?,
        ) = JobRecord(RecordType.Replace, old, trashId)

        private companion object {
            const val IN_TRASH = "The old file is in Trash, but the new one did not take its place"
            const val UNSETTLED =
                "Cancelled while the card was out: the old file may be in Trash or deleted, and the new one missing"
            const val LOST = "The old file was deleted, but the new one did not take its place"
        }
    }

/**
 * Whether [path] is gone while [folder] is there. `NotFound` alone is no proof: a card that was pulled out
 * answers the same for every path.
 */
internal suspend fun FileSystemProvider.surelyGone(
    path: FsPath,
    folder: FsPath = path.parent(),
): Boolean = stat(path).isNotFound() && stat(folder) is FsResult.Ok
