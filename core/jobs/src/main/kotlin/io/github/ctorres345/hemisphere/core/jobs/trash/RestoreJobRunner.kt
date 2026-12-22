package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.JobContext
import io.github.ctorres345.hemisphere.core.jobs.JobCursor
import io.github.ctorres345.hemisphere.core.jobs.JobRecord
import io.github.ctorres345.hemisphere.core.jobs.JobRunner
import io.github.ctorres345.hemisphere.core.jobs.JobVolumes
import io.github.ctorres345.hemisphere.core.jobs.VolumeLocks
import io.github.ctorres345.hemisphere.core.jobs.conflict.Incoming
import io.github.ctorres345.hemisphere.core.jobs.conflict.NameConflicts
import io.github.ctorres345.hemisphere.core.jobs.conflict.OldFiles
import io.github.ctorres345.hemisphere.core.jobs.conflict.Placement
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.asConflictSide
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Puts Trash items back where they were (architecture §5 "Restore"). The place comes from the item's info
 * file, read again now; one of unknown origin is refused. Missing parent folders are made, then the entry
 * goes back in one `move`. A taken name is a conflict: Skip, Keep both, or Replace for a file onto a file.
 * A folder is never merged into another: that is a conflict too.
 *
 * The final path is saved right before the move (`renameDue`), so a run that died after it knows on resume
 * that the item it finds gone is restored. The volume's lock is held only while the entry moves, never
 * while the user decides.
 */
internal class RestoreJobRunner
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        private val locks: VolumeLocks,
        private val support: TrashSupport,
        private val oldFiles: OldFiles,
        database: StateDatabase,
    ) : JobRunner {
        private val index = database.trash()

        override suspend fun run(job: JobContext) {
            val conflicts = mutableMapOf<VolumeId, NameConflicts>()
            val jobVolumes = JobVolumes(volumes, job.request)
            job.eachTrashItem(job.request.roots, jobVolumes, "Nothing could be restored") { step ->
                val id = step.place.trashId()
                val volume = step.place.volume
                volumes.awaitVolume(volume)
                val trash = support.existingFor(volume)
                val limits = (volumes.limitsFor(volume) as? FsResult.Ok)?.value
                if (id == null || trash == null || limits == null) {
                    ItemEnd.Failed(step.place, FsError.Unsupported)
                } else {
                    val names =
                        conflicts.getOrPut(volume) {
                            NameConflicts(job, trash.provider, limits, oldFiles, merges = false)
                        }
                    RestoreItem(step, id, trash, names, jobVolumes).run()
                }
            }
        }

        /** Tidies up after an item that was moved back before the job died, and records a Replace it stopped in. */
        override suspend fun cancelled(
            request: JobRequest,
            cursor: JobCursor,
        ): List<JobRecord> {
            val place = cursor.lastItem?.toIntOrNull()?.let(request.roots::getOrNull)
            val id = place?.trashId()
            val trash = place?.let { support.existingFor(it.volume) }
            if (cursor.renameDue && id != null && trash != null) {
                locks.withVolumes(setOf(place.volume)) { trash.tidy(id, index) }
            }
            return oldFiles.unfinished(cursor)
        }

        private suspend fun TrashFolder.forgetMoved(id: String) {
            if (provider.entries(idFolder(id), missingIsEmpty = false)?.isEmpty() == true) {
                provider.delete(idFolder(id))
                provider.delete(infoFile(id))
                index.deleteOne(root.volume.value, id)
            }
        }

        private inner class RestoreItem(
            private val step: TrashStep,
            private val id: String,
            private val trash: TrashFolder,
            private val names: NameConflicts,
            private val jobVolumes: JobVolumes,
        ) {
            private val provider = trash.provider
            private val lock = setOf(trash.root.volume)
            private var saved = if (step.job.cursor.lastItem == step.start.lastItem) step.job.cursor else step.start

            suspend fun run(): ItemEnd {
                if (movedByEarlierRun()) return ItemEnd.Done
                val file = provider.readInfo(trash.infoFile(id))
                val linked = provider.isLink(trash.idFolder(id))
                val held = provider.entries(trash.idFolder(id), missingIsEmpty = false)
                val info = (file as? InfoFile.Known)?.info
                val entry = info?.let { trash.entryOf(it, held.orEmpty()) }
                return when {
                    file == null || held == null -> {
                        ItemEnd.Failed(step.place, notReadable())
                    }

                    linked || info == null || entry == null -> {
                        ItemEnd.Failed(
                            step.place,
                            FsError.Unsupported,
                            UNKNOWN_ORIGIN,
                        )
                    }

                    else -> {
                        restore(info, entry)
                    }
                }
            }

            private suspend fun movedByEarlierRun(): Boolean {
                val target = saved.target.takeIf { saved.renameDue } ?: return false
                return provider.stat(target) is FsResult.Ok && locks.withVolumes(lock) { trash.tidy(id, index) }
            }

            private suspend fun notReadable(): FsError =
                if (provider.stat(trash.infoFile(id)).isNotFound()) FsError.NotFound else FsError.Io("info file")

            private suspend fun restore(
                info: TrashInfo,
                entry: Entry,
            ): ItemEnd {
                val source = trash.idFolder(id).child(entry.name, entry.ref)
                val refused = info.path.firstNotNullOfOrNull { InternalEntries.checkName(it, names.limits) }
                val parent = if (refused == null) makeFolders(info.path.dropLast(1)) else FsResult.Err(refused)
                return when (parent) {
                    is FsResult.Err -> ItemEnd.Failed(source, parent.error)
                    is FsResult.Ok -> placeIn(parent.value, source, info.path.last(), entry)
                }
            }

            private suspend fun placeIn(
                parent: FsPath,
                source: FsPath,
                name: String,
                entry: Entry,
            ): ItemEnd {
                val incoming = Incoming(source, name, entry.asConflictSide(), parent)
                val places = names.placesFor(incoming, beforeAsking = ::forgetSavedTarget)
                var end: ItemEnd? = null
                while (end == null) {
                    end =
                        when (val place = places.next()) {
                            is Placement.Write -> put(source, parent.child(place.name), place)
                            Placement.Skip -> ItemEnd.Skipped(source)
                            Placement.NoName -> ItemEnd.Failed(source, FsError.AlreadyExists)
                        }
                }
                return end
            }

            /** The folder at [path], after making each missing one; a link or a file in the way is an error. */
            private suspend fun makeFolders(path: List<String>): FsResult<FsPath> {
                var folder = trash.root
                for (name in path) {
                    folder = folder.child(name)
                    val error = makeFolder(folder)
                    if (error != null) return FsResult.Err(error)
                }
                return FsResult.Ok(folder)
            }

            private suspend fun makeFolder(folder: FsPath): FsError? {
                if (provider.isLink(folder)) return FsError.Unsupported
                val found = provider.stat(folder)
                val there = if (found.isNotFound()) provider.createDirectory(folder) else found
                return when (there) {
                    is FsResult.Err -> there.error
                    is FsResult.Ok -> FsError.AlreadyExists.takeIf { there.value.kind != Entry.Kind.Folder }
                }
            }

            /** Moves [source] to [target], after the file a Replace gives up; `null` when the name is taken. */
            private suspend fun put(
                source: FsPath,
                target: FsPath,
                place: Placement.Write,
            ): ItemEnd? {
                val (removal, cleared) =
                    place.replacing?.let { oldFiles.replace(provider, it, savedFor(target), ::save) }
                        ?: (OldFiles.Removal.NothingThere to savedFor(target))
                return when (removal) {
                    OldFiles.Removal.Changed -> null.also { forgetSavedTarget() }
                    is OldFiles.Removal.Failed -> ItemEnd.Failed(source, removal.error)
                    else -> moveBack(source, target, cleared)
                }
            }

            private fun savedFor(target: FsPath): JobCursor =
                if (saved.target == target) saved else step.start.copy(target = target)

            private suspend fun moveBack(
                source: FsPath,
                target: FsPath,
                cleared: JobCursor,
            ): ItemEnd? {
                save(cleared.copy(renameDue = true))
                val moved = locks.withVolumes(lock) { withContext(NonCancellable) { moveAndForget(source, target) } }
                return when {
                    moved is FsResult.Ok -> ItemEnd.Done
                    moved == NAME_TAKEN -> null.also { forgetSavedTarget() }
                    else -> ItemEnd.Failed(source, (moved as FsResult.Err).error)
                }
            }

            private suspend fun moveAndForget(
                source: FsPath,
                target: FsPath,
            ): FsResult<Unit> =
                when (val moved = provider.move(source, target)) {
                    is FsResult.Ok -> {
                        FsResult.Ok(Unit).also { trash.forgetMoved(id) }
                    }

                    is FsResult.Err -> {
                        if (hasLanded(
                                source,
                                target,
                            )
                        ) {
                            FsResult.Ok(Unit).also { trash.tidy(id, index) }
                        } else {
                            moved
                        }
                    }
                }

            /** Whether a move that reported an error happened all the same (SAF): neither name is left in Trash. */
            private suspend fun hasLanded(
                source: FsPath,
                target: FsPath,
            ): Boolean {
                val held = provider.entries(trash.idFolder(id), missingIsEmpty = false)
                val left = held != null && held.none { it.name == source.name || it.name == target.name }
                return left && provider.stat(target) is FsResult.Ok
            }

            private suspend fun forgetSavedTarget() {
                if (saved != step.start) save(step.start)
            }

            private suspend fun save(
                cursor: JobCursor,
                records: List<JobRecord> = emptyList(),
            ) {
                step.job.checkpoint(cursor, step.progress, records)
                saved = cursor
            }
        }

        internal companion object {
            const val UNKNOWN_ORIGIN = "Unknown origin"
            private val NAME_TAKEN = FsResult.Err(FsError.AlreadyExists)
        }
    }
