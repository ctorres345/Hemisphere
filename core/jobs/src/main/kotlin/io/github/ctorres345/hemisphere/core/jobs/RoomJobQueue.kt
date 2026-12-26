package io.github.ctorres345.hemisphere.core.jobs

import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import io.github.ctorres345.hemisphere.core.data.text.FileClaims
import io.github.ctorres345.hemisphere.core.jobs.db.FINISHED
import io.github.ctorres345.hemisphere.core.jobs.db.JobsDao
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.db.savedRequest
import io.github.ctorres345.hemisphere.core.jobs.db.savedStatus
import io.github.ctorres345.hemisphere.core.jobs.db.toEntity
import io.github.ctorres345.hemisphere.core.jobs.db.toState
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoLog
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobConflict
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.UndoableJob
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.queuedState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * [JobQueue] over `state.db`. One mutex orders every change: the in-memory list is what
 * [observe] shows, and Room is the saved copy. On start, `Running` and `WaitingForConflict` rows become `Paused`, saved
 * `Queued` jobs are scheduled again (they never started), and every call waits for that.
 *
 * A pause or cancel records what was asked, then cancels the runner's coroutine; when it ends,
 * its progress is flushed and the status written, and its slot frees for the next job. A job
 * that ends `Cancelled`, running or not, then gets its runner's [JobRunner.discard]. A job
 * waiting on a conflict keeps its slot, since its runner is still running and only suspended in [ask].
 *
 * A job's final status is shown even when its write fails (a full disk); it is kept in
 * [unsaved] and written on the queue's next change, so once writes succeed again a failed job
 * never comes back `Queued`. A process death before then loses it (see [UnsavedStatuses]).
 *
 * When a volume goes away, every unfinished job that touches it becomes `Paused` with [VOLUME_GONE]
 * ([pauseJobsOnMissingVolumes]), and [VolumeGuard] checks the card before it runs again ([KnownCards]).
 */
@Suppress("TooManyFunctions") // one method per queue call, plus what they share
internal class RoomJobQueue(
    private val database: StateDatabase,
    private val runners: Map<JobKind, JobRunner>,
    private val scope: CoroutineScope,
    private val clock: () -> Long,
    private val cards: QueueCards,
    private val dao: JobsDao = database.jobs(),
) : JobQueue,
    FileClaims {
    private val undoLog = UndoLog(database)
    private val failures = FailureLog(database.failures())
    private val lock = Mutex()
    private val states = MutableStateFlow<List<JobState>>(emptyList())
    private val requests = mutableMapOf<JobId, JobRequest>()
    private val running = mutableMapOf<JobId, Job>()

    /** What [claim] holds now, as requests, so that one rule compares them. */
    private val claimed = mutableListOf<JobRequest>()
    private val stopAs = mutableMapOf<JobId, JobStatus>()
    private val guard = VolumeGuard(cards.volumes)
    private val pausingForMissingVolume = mutableSetOf<JobId>()
    private val knownCards = KnownCards()
    private val cleanup = CancelCleanup(dao, runners, cards.leftovers, undoLog, scope)
    private val desk = ConflictDesk(database, dao)
    private val unsaved = UnsavedStatuses(dao) { id, status, error -> states.show(id, status, error) }

    @Volatile private var ready: Deferred<Unit> = loadAsync()

    init {
        ready.start()
        scope.launch { cards.volumes.removals().collect { pauseJobsOnMissingVolumes(it) } }
    }

    override suspend fun enqueue(request: JobRequest): EnqueueResult = locked { admit(request) }

    /**
     * Queues [request] unless its paths are in use; [onSaved] runs in the transaction that saves it. A caller
     * cancelled before the save queues nothing. Once it begins the rest runs too, so no job is saved but not shown.
     */
    private suspend fun admit(
        request: JobRequest,
        onSaved: suspend () -> Unit = {},
    ): EnqueueResult {
        currentCoroutineContext().ensureActive()
        return withContext(NonCancellable) { saveAndList(request, onSaved) }
    }

    private suspend fun saveAndList(
        request: JobRequest,
        onSaved: suspend () -> Unit,
    ): EnqueueResult {
        val saved =
            database.withTransaction {
                if (isInUse(request)) null else dao.insert(request.toEntity()).also { onSaved() }
            }
        return if (saved == null) {
            EnqueueResult.InUse
        } else {
            val id = JobId(saved)
            requests[id] = request
            knownCards.queued(id)
            states.update { it + request.queuedState(id) }
            schedule()
            EnqueueResult.Accepted(id)
        }
    }

    /** Whether an unfinished job, or a claim, has a path that [request] needs. Under [lock]. */
    private suspend fun isInUse(request: JobRequest): Boolean =
        (dao.unfinished(FINISHED).mapNotNull { it.savedRequest() } + claimed)
            .any { PathOverlap.clashes(request, it) }

    override suspend fun <T : Any> claim(
        path: FsPath,
        block: suspend () -> T,
    ): T? {
        // Claims what a rename of it would: the entry itself, for this one alone.
        val claim = JobRequest(JobKind.Rename, listOf(path))
        val isFree =
            locked { !isInUse(claim) && claimed.add(claim) }
        if (!isFree) return null
        return try {
            block()
        } finally {
            withContext(NonCancellable) { lock.withLock { claimed -= claim } }
        }
    }

    override suspend fun undoable(): UndoableJob? {
        awaitCleanup()
        return locked { undoLog.last() }
    }

    override suspend fun undo(id: JobId): EnqueueResult? =
        // In the queue's scope: a caller that goes away must not leave the job cancelled but not undone.
        scope
            .async {
                stopForUndo(id)
                awaitCleanup()
                locked { undoLog.reverseOf(id)?.let { reverse -> admit(reverse) { undoLog.claim(reverse) } } }
            }.await()

    private suspend fun awaitCleanup() {
        // A job is shown as Cancelled just before its cleanup starts, both under the lock.
        locked { }
        cleanup.await()
    }

    /** Cancels job [id] if it is not finished and waits for its end, when its kind has Undo. */
    private suspend fun stopForUndo(id: JobId) {
        val canStop =
            locked { states.statusOf(id)?.isFinished == false && requests[id]?.kind?.isUndoable == true }
        if (canStop) {
            cancel(id)
            states.first { list -> list.firstOrNull { it.id == id }?.status?.isFinished != false }
        }
    }

    @Suppress("SwallowedException") // A full disk: the next call loads again.
    override suspend fun awaitSavedJobs() {
        try {
            awaitLoaded()
        } catch (e: SQLiteException) {
            return
        }
    }

    override fun observe(): StateFlow<List<JobState>> = states.asStateFlow()

    override suspend fun pause(id: JobId) = stop(id, JobStatus.Paused)

    override suspend fun cancel(id: JobId) = stop(id, JobStatus.Cancelled)

    override suspend fun resume(
        id: JobId,
        sameVolume: Boolean,
    ) = locked {
        val paused = states.value.firstOrNull { it.id == id && it.status == JobStatus.Paused }
        if (paused != null) {
            if (sameVolume) knownCards.proven(id)
            unsaved.write(id, JobStatus.Queued)
            schedule()
        }
    }

    override suspend fun resolve(
        id: JobId,
        conflict: ConflictId,
        choice: ConflictChoice,
        applyToAll: Boolean,
    ): Boolean =
        locked {
            desk.answer(id, conflict, choice, applyToAll).also { answered ->
                if (answered) states.show(id, JobStatus.Running)
            }
        }

    private suspend fun ask(
        id: JobId,
        details: ConflictDetails,
    ): ConflictChoice =
        locked {
            desk.standing(id, details)?.let { CompletableDeferred(it) }
                ?: desk.open(id, details).let { (conflict, answer) ->
                    states.show(id, JobStatus.WaitingForConflict, conflict = conflict)
                    answer
                }
        }.await()

    override suspend fun markFailuresSeen(ids: Set<JobId>) =
        locked {
            val shown = states.value.filter { it.id in ids && it.hasFailures }.mapTo(mutableSetOf()) { it.id }
            failures.seen(shown)
            states.update { list -> list.map { if (it.id in shown) it.copy(failureSeen = true) else it } }
        }

    override suspend fun clearFinished() =
        locked {
            // By the ids shown as finished, so a job whose final status write failed goes too.
            // Records and conflicts are deleted explicitly, not left to the foreign-key cascade.
            val hiding =
                (dao.renamesWithTemp() + dao.finishedCopiesWithTemp(FINISHED)).mapTo(mutableSetOf()) { JobId(it.id) }
            val cleared =
                states.value
                    .filter { it.status.isFinished && it.id !in hiding }
                    .map { it.id }
                    .toSet()
            val ids = cleared.map { it.value }
            // In chunks: SQLite before 3.32 (API 26-29) binds at most 999 variables.
            database.withTransaction {
                ids.chunked(MAX_SQL_VARIABLES).forEach { chunk ->
                    dao.deleteRecordsOf(chunk)
                    dao.deleteConflictsOf(chunk)
                    dao.deleteJobs(chunk)
                }
            }
            states.update { list -> list.filterNot { it.id in cleared } }
            cleared.forEach { id ->
                requests.remove(id)
                knownCards.forget(id)
                unsaved.drop(id)
            }
        }

    /**
     * Pauses or cancels: a running job, or one waiting on a conflict, through its coroutine; a queued one
     * at once; a paused one only to cancel it.
     */
    private suspend fun stop(
        id: JobId,
        status: JobStatus,
    ) = locked {
        val job = running[id]
        val current = states.statusOf(id)
        if (job != null) {
            // A pending cancel is never turned back into a pause.
            if (stopAs[id] != JobStatus.Cancelled) stopAs[id] = status
            job.cancel()
        } else if (current == JobStatus.Queued || (status == JobStatus.Cancelled && current == JobStatus.Paused)) {
            if (status == JobStatus.Cancelled) {
                cleanup.cancelled(id, requests[id]) { unsaved.write(id, status) }
            } else {
                unsaved.write(id, status)
            }
        }
    }

    @Suppress("SwallowedException") // A full disk: tried again after RETRY_MS.
    private suspend fun pauseJobsOnMissingVolumes(removed: Set<VolumeId>) {
        while (true) {
            try {
                return locked {
                    states.value
                        .filterNot { it.status.isFinished }
                        .filter { job ->
                            val touched = requests[job.id]?.volumes.orEmpty()
                            touched.any { it in removed } || cards.volumes.anyMissing(touched)
                        }.forEach { pauseForVolume(it) }
                }
            } catch (e: SQLiteException) {
                delay(RETRY_MS)
            }
        }
    }

    private suspend fun pauseForVolume(job: JobState) {
        knownCards.forget(job.id)
        val runner = running[job.id]
        if (runner != null) {
            pausingForMissingVolume += job.id
            stopAs.putIfAbsent(job.id, JobStatus.Paused)
            runner.cancel()
        } else if (job.status != JobStatus.Paused || job.error != VOLUME_GONE || job.needsVolumeConfirmation) {
            unsaved.write(job.id, JobStatus.Paused, VOLUME_GONE)
        }
    }

    /**
     * Runs [block] once the saved jobs are loaded, under the queue's one lock, after writing the
     * statuses an earlier write failed to save.
     */
    private suspend fun <T> locked(block: suspend () -> T): T {
        awaitLoaded()
        return lock.withLock {
            unsaved.save()
            failures.save()
            block()
        }
    }

    /**
     * Loads the saved jobs once started. Start it only when [ready] holds it: a job it schedules can end
     * at once, and its end waits for [ready].
     */
    private fun loadAsync(): Deferred<Unit> = scope.async(start = CoroutineStart.LAZY) { lock.withLock { load() } }

    /** A failed load (a locked or full disk) is rethrown to this caller and tried again by the next. */
    private suspend fun awaitLoaded() {
        val loading = ready
        try {
            loading.await()
        } catch (e: SQLiteException) {
            if (ready === loading) {
                ready = loadAsync()
                ready.start()
            }
            throw e
        }
    }

    private suspend fun load() {
        requests.clear()
        dao.pauseRunning()
        undoLog.dropLeftovers()
        val conflicts = desk.unanswered()
        val failed = failures.counts()
        states.value =
            dao.all().map { row ->
                val request = row.savedRequest()
                val asked = conflicts[JobId(row.id)].takeUnless { row.savedStatus().isFinished }
                val state = row.toState(request).copy(conflict = asked).leaving(failed[JobId(row.id)])
                when {
                    request != null -> {
                        state.also { requests[it.id] = request }
                    }

                    state.status.isFinished -> {
                        state
                    }

                    else -> {
                        dao.setStatus(row.id, JobStatus.Failed.name, DAMAGED)
                        state.copy(status = JobStatus.Failed, error = DAMAGED)
                    }
                }
            }
        schedule()
    }

    private suspend fun schedule() {
        fun slot(id: JobId) = requests[id]?.let { Scheduler.slot(id, it) }
        // Again while a pick failed to start: its slot stayed free for a job this pass skipped.
        do {
            val queued = states.value.filter { it.status == JobStatus.Queued }.mapNotNull { slot(it.id) }
            val launched = Scheduler.toStart(queued, running.keys.mapNotNull(::slot)).map { start(it) }
        } while (false in launched)
    }

    /**
     * Starts one job and returns whether its runner launched. A failed write (a full disk) fails
     * that job in memory and never stops the others.
     */
    @OptIn(DelicateCoroutinesApi::class)
    private suspend fun start(id: JobId): Boolean {
        val request = requests.getValue(id)
        val runner = runners[request.kind]
        return try {
            val row = dao.byId(id.value)
            if (runner == null || row == null) {
                unsaved.writeOrKeep(id, JobStatus.Failed, "No runner for ${request.kind}")
                false
            } else {
                unsaved.write(id, JobStatus.Running)
                val context =
                    RoomJobContext(row, database, clock, dao, desk.of(id) { ask(id, it) }) { progress, item ->
                        states.patch(id) { it.copy(progress = progress, currentItem = item) }
                    }
                // ATOMIC: a pause or cancel that lands before the coroutine is dispatched still runs
                // execute(), so its finish() frees the slot and writes the status.
                val card = knownCards.stateOf(id)
                running[id] = scope.launch(start = CoroutineStart.ATOMIC) { execute(context, runner, card) }
                true
            }
        } catch (e: SQLiteException) {
            unsaved.showAndKeep(id, JobStatus.Failed, e.message)
            false
        }
    }

    /**
     * Runs a job to its end. A runner's crash fails its job instead of the app. A cancellation that
     * no pause or cancel asked for (a runner's own timeout) fails the job too, so it never pauses
     * silently.
     */
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private suspend fun execute(
        context: RoomJobContext,
        runner: JobRunner,
        card: CardState,
    ) {
        var status: JobStatus? = null
        var error: String? = null
        var needsConfirmation = false
        var cardPassed = false
        try {
            context.mayAppend = guard.check(context.request, context.cursor, card)
            cardPassed = true
            runner.run(context)
            status = JobStatus.Done
        } catch (e: CancellationException) {
            // Stopped from outside: finish() reads whether that was a pause or a cancel.
            if (currentCoroutineContext().isActive) {
                status = JobStatus.Failed
                error = e.message ?: STOPPED
            }
        } catch (e: JobPausedException) {
            error = e.message
            needsConfirmation = e.needsVolumeConfirmation
        } catch (e: Throwable) {
            // Any Throwable, so a runner's Error (a TODO() stub) fails its job instead of the app.
            status = JobStatus.Failed
            error = e.message ?: e::class.simpleName
        } finally {
            withContext(NonCancellable) {
                val failedAsCardIsOut =
                    status == JobStatus.Failed && JobVolumes(cards.volumes, context.request).areGone()
                if (failedAsCardIsOut) {
                    status = null
                    error = VOLUME_GONE
                }
                finish(context, status, error, needsConfirmation, cardPassed)
            }
        }
    }

    /**
     * Frees the job's slot and writes how it ended: [status], or when it was stopped or paused itself,
     * what was asked (Paused when nothing was, as when the app shuts down). The in-memory state is updated
     * even when the write fails, so a full disk never leaves a job shown as running, and the status
     * is kept to write on the next change. A failed progress flush never skips the status write.
     */
    @Suppress("SwallowedException") // The progress stays as last saved; the status still lands.
    private suspend fun finish(
        context: RoomJobContext,
        status: JobStatus?,
        error: String?,
        needsConfirmation: Boolean,
        cardPassed: Boolean,
    ) = locked {
        val id = context.id
        running.remove(id)
        desk.close(id)
        val cardIsOut = pausingForMissingVolume.remove(id) || error == VOLUME_GONE
        val reason = if (cardIsOut) VOLUME_GONE else error
        if (cardIsOut) {
            knownCards.forget(id)
        } else if (cardPassed) {
            knownCards.proven(id, movedOn = context.isPastStart)
        }
        val asked = stopAs.remove(id)
        val ended =
            when {
                status != null -> status
                asked != null -> asked
                else -> JobStatus.Paused
            }
        try {
            context.flushWhileRunning()
        } catch (ignored: SQLiteException) {
        }
        when (ended) {
            JobStatus.Paused -> {
                unsaved.writeOrKeep(id, ended, reason)
                if (needsConfirmation) states.patch(id) { it.copy(needsVolumeConfirmation = true) }
            }

            JobStatus.Cancelled -> {
                cleanup.cancelled(id, requests[id]) { unsaved.writeOrKeep(id, ended, null) }
            }

            else -> {
                val message = messageShowingItemsFailed(id, error)
                undoLog.ending(id, context.request) { unsaved.writeOrKeep(id, ended, message) }
                if (ended == JobStatus.Failed) cleanup.releaseLater(id)
            }
        }
        schedule()
    }

    /**
     * The message job [id] ends with: its own [error], or why the first item it could not do failed. It also shows
     * how many items those are, and how many originals a move left behind. Call it before the job is shown as
     * done, so that it is never seen done with nothing left out.
     */
    private suspend fun messageShowingItemsFailed(
        id: JobId,
        error: String?,
    ): String? {
        val failed = failures.of(id) ?: return error
        states.patch(id) { it.leaving(failed) }
        return error ?: failed.reason
    }

    private companion object {
        const val RETRY_MS = 5_000L
        const val DAMAGED = "This saved job could not be read"
        const val STOPPED = "The job stopped unexpectedly"
        const val MAX_SQL_VARIABLES = 999
    }
}

/** This state with what the job left undone. */
private fun JobState.leaving(failed: FailedItems?): JobState =
    copy(itemsFailed = failed?.count ?: 0, originalsKept = failed?.originalsKept ?: 0)

/** Replaces job [id]'s state with [change] of it. */
private fun MutableStateFlow<List<JobState>>.patch(
    id: JobId,
    change: (JobState) -> JobState,
) = update { list -> list.map { if (it.id == id) change(it) else it } }

private fun MutableStateFlow<List<JobState>>.show(
    id: JobId,
    status: JobStatus,
    error: String? = null,
    conflict: JobConflict? = null,
) = patch(id) {
    val kept = it.conflict.takeUnless { status == JobStatus.Running || status.isFinished }
    it.copy(status = status, error = error, conflict = conflict ?: kept, needsVolumeConfirmation = false)
}

private fun StateFlow<List<JobState>>.statusOf(id: JobId): JobStatus? = value.firstOrNull { it.id == id }?.status
