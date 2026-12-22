package io.github.ctorres345.hemisphere.core.jobs

import androidx.room.withTransaction
import io.github.ctorres345.hemisphere.core.jobs.db.JobEntity
import io.github.ctorres345.hemisphere.core.jobs.db.JobsDao
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.savedCursor
import io.github.ctorres345.hemisphere.core.jobs.db.savedProgress
import io.github.ctorres345.hemisphere.core.jobs.db.savedRequest
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.encode
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * One run of a job. Progress goes live through [publish] at once and to `state.db` at most once
 * every [SAVE_INTERVAL_MS]; an item's cursor, progress and records are saved in one transaction.
 * Every write is guarded by the `Running` status, so a late write never undoes a pause or cancel.
 * Used from the runner's coroutine only, then [flushWhileRunning] once it ends.
 */
internal class RoomJobContext(
    row: JobEntity,
    private val database: StateDatabase,
    private val clock: () -> Long,
    private val dao: JobsDao,
    private val asked: AskedConflicts,
    private val publish: (JobProgress, FsPath?) -> Unit,
) : JobContext {
    override val id: JobId = JobId(row.id)
    override val request: JobRequest = checkNotNull(row.savedRequest()) { "A damaged job never runs" }
    override val cursor: JobCursor = row.savedCursor()
    override val savedProgress: JobProgress = row.savedProgress()
    override var mayAppend: Boolean = true

    /**
     * Whether this run has saved a place past the one it started from: it replaced the temp file an
     * earlier run left, or finished that item. What the cursor names is then this run's own.
     */
    var isPastStart: Boolean = false
        private set
    private var progress: JobProgress = savedProgress
    private var item: FsPath? = null
    private var lastSave: Long? = null
    private var unsaved = false

    override suspend fun progress(
        progress: JobProgress,
        currentItem: FsPath?,
    ) {
        this.progress = progress
        item = currentItem
        unsaved = true
        publish(progress, currentItem)
        val last = lastSave
        if (last == null || clock() - last >= SAVE_INTERVAL_MS) save()
    }

    override suspend fun itemFinished(
        cursor: JobCursor,
        progress: JobProgress,
        records: List<JobRecord>,
    ) = save(cursor, progress, records, finished = true)

    override suspend fun checkpoint(
        cursor: JobCursor,
        progress: JobProgress,
        records: List<JobRecord>,
    ) = save(cursor, progress, records, finished = false)

    override fun conflictOf(source: FsPath): AskedConflict? = asked.of(source)

    override suspend fun ask(conflict: ConflictDetails): ConflictChoice {
        // HEM-48: progress is saved only while the job is Running, so before it waits.
        flushWhileRunning()
        return asked.ask(conflict)
    }

    override suspend fun keepName(
        source: FsPath,
        name: String,
    ) = asked.keepName(source, name)

    private suspend fun save(
        cursor: JobCursor,
        progress: JobProgress,
        records: List<JobRecord>,
        finished: Boolean,
    ) {
        this.progress = progress
        publish(progress, item)
        // The item is already done on disk, so a pause or cancel never rolls its cursor and
        // records back: the commit completes, and the stop lands at the runner's next suspension.
        withContext(NonCancellable) {
            database.withTransaction {
                val saved =
                    dao.saveCursor(
                        id.value,
                        cursor.lastItem,
                        cursor.bytesDone,
                        cursor.tempCounter,
                        cursor.tempPath?.encode(),
                        cursor.currentItem,
                        cursor.sourceSize,
                        cursor.sourceModified,
                        cursor.renameDue,
                        cursor.target?.encode(),
                        cursor.replacing,
                        cursor.replaced,
                    )
                if (saved > 0) {
                    saveProgress()
                    if (records.isNotEmpty()) dao.insertRecords(records.map { it.toEntity(id) })
                    if (finished) asked.dropSettled()
                }
            }
            if (cursor.isPast(this@RoomJobContext.cursor)) isPastStart = true
        }
        lastSave = clock()
        unsaved = false
    }

    /**
     * Saves progress not yet written. Called once the runner has stopped and before its status
     * changes: saves are guarded by the `Running` status, so a later call writes nothing.
     */
    suspend fun flushWhileRunning() {
        if (unsaved) save()
    }

    private suspend fun save() {
        saveProgress()
        lastSave = clock()
        unsaved = false
    }

    private suspend fun saveProgress() =
        dao.saveProgress(
            id.value,
            progress.itemsDone,
            progress.itemsTotal,
            progress.bytesDone,
            progress.bytesTotal,
            item?.encode(),
        )

    private fun JobCursor.isPast(start: JobCursor): Boolean =
        tempPath != start.tempPath || (tempPath == null && this != start)

    companion object {
        const val SAVE_INTERVAL_MS = 1_000L
    }
}
