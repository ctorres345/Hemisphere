package io.github.ctorres345.hemisphere.core.jobs.trash

import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.InternalEntries
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.TrashIndexEntity
import io.github.ctorres345.hemisphere.core.jobs.db.pathOrNull
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.TrashItem
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.root
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import java.time.Instant
import javax.inject.Inject

/** What is in Trash now (architecture §5), for the Trash screen. */
interface TrashRepository {
    /**
     * The items of every mounted volume that can have Trash, last deleted first. A removed card's items are
     * left out until it comes back. The first list waits for a card that is slow to answer at start.
     * Emits again on each change.
     */
    fun observe(): Flow<List<TrashItem>>
}

/** The Trash index, cut to the volumes that are mounted. */
internal class RoomTrashRepository
    @Inject
    constructor(
        private val volumes: VolumeRepository,
        database: StateDatabase,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : TrashRepository {
        private val index = database.trash()

        override fun observe(): Flow<List<TrashItem>> =
            combine(index.observe(), volumes.observeSettledVolumes()) { rows, mounted ->
                val roots = mounted.filter { it.mayHaveTrash }.associate { it.id.value to it.root() }
                rows.mapNotNull { row -> roots[row.volumeId]?.let { row.toItem(it) } }
            }.conflate().flowOn(ioDispatcher)

        private fun TrashIndexEntity.toItem(root: FsPath) =
            TrashItem(
                place = root.descend(listOf(InternalEntries.TRASH_FOLDER, TrashFolder.FILES, trashName)),
                name = name,
                kind = Entry.Kind.entries.firstOrNull { it.name == kind } ?: Entry.Kind.File,
                size = size,
                origin = originalPath?.let(::pathOrNull),
                deletedAt = deletedAt?.let(Instant::ofEpochMilli),
            )
    }

/** Builds the jobs on Trash items. Each claims its items' folders, so no two jobs take one item. */
object TrashRequests {
    /** Puts [items] back where they were. */
    fun restore(items: List<TrashItem>) = JobRequest(JobKind.Restore, items.map { it.place })

    /** Deletes [items] for good. */
    fun delete(items: List<TrashItem>) = JobRequest(JobKind.DeleteFromTrash, items.map { it.place })

    /**
     * Empties one volume's Trash of [items], which are all on it. The one root is the Trash folder, so the
     * job claims all of it, and the ids are its options: only what the user saw goes, not what is trashed
     * before the job's turn, and a full Trash still fits in one row.
     */
    fun empty(items: List<TrashItem>): JobRequest {
        val trash =
            items
                .first()
                .place
                .parent()
                .parent()
        require(items.all { it.place.parent().parent() == trash }) { "One volume's items" }
        return JobRequest(
            JobKind.DeleteFromTrash,
            listOf(trash),
            options = items.joinToString(",") { it.place.name.orEmpty() },
        )
    }

    /** The folders of the items [request] is about. A root that is no Trash item is kept, for the runner to refuse. */
    internal fun places(request: JobRequest): List<FsPath> =
        request.roots.flatMap { root ->
            if (root.segments == listOf(InternalEntries.TRASH_FOLDER)) {
                request.options
                    .split(',')
                    .filter { it.isTrashId() }
                    .map { root.child(TrashFolder.FILES).child(it) }
            } else {
                listOf(root)
            }
        }
}
