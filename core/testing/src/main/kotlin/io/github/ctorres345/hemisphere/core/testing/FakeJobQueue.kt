package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.PathClaims
import io.github.ctorres345.hemisphere.core.model.ConflictChoice
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.UndoableJob
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.queuedState
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * A queue that runs nothing: enqueued jobs stay `Queued` until a test moves them with [setState].
 * Set [refuseNext] to answer the next enqueue with "In use by a job".
 */
@Suppress("TooManyFunctions") // one method per queue call, plus what they share
class FakeJobQueue : JobQueue {
    private val states = MutableStateFlow<List<JobState>>(emptyList())
    private var nextId = 1L

    /** Every request this queue accepted, oldest first. */
    val enqueued = mutableListOf<JobRequest>()

    /** Every conflict answer this queue took, oldest first. */
    val answers = mutableListOf<Answer>()

    /** The jobs resumed with the user's word that the card is the same one, oldest first. */
    val confirmedCards = mutableListOf<JobId>()

    var refuseNext = false

    /** Set it to make the next enqueue throw it, as a queue that cannot write its database. */
    var failNext: RuntimeException? = null

    /** Set it to hold the next enqueue until it completes, as a write that a cancelled caller cannot stop. */
    var saving: Job = Job().apply { complete() }

    override suspend fun enqueue(request: JobRequest): EnqueueResult {
        withContext(NonCancellable) {
            saving.join()
            failNext?.let {
                failNext = null
                throw it
            }
        }
        if (refuseNext) {
            refuseNext = false
            return EnqueueResult.InUse
        }
        val id = JobId(nextId++)
        enqueued += request
        states.update { it + request.queuedState(id) }
        return EnqueueResult.Accepted(id)
    }

    private val claims = PathClaims()

    /** As the real queue does between claims. It looks at no jobs: set [refuseNext] for a path in use by one. */
    override suspend fun <T : Any> withClaim(
        paths: List<FsPath>,
        block: suspend () -> T,
    ): T? {
        val refused = refuseNext.also { refuseNext = false }
        return if (refused) null else claims.hold(paths, block = block)
    }

    /** Set it to hold [awaitSavedJobs] until it completes, as a queue that still reads its database. */
    var loading: Job = Job().apply { complete() }

    override suspend fun awaitSavedJobs() = loading.join()

    override fun observe(): StateFlow<List<JobState>> = states.asStateFlow()

    override suspend fun pause(id: JobId) =
        move(id, JobStatus.Paused) {
            it == JobStatus.Queued ||
                it == JobStatus.Running ||
                it == JobStatus.WaitingForConflict
        }

    override suspend fun resume(
        id: JobId,
        sameVolume: Boolean,
    ) {
        if (sameVolume) confirmedCards += id
        move(id, JobStatus.Queued) { it == JobStatus.Paused }
    }

    /**
     * Takes the answer when the job's state (see [setState]) waits on [conflict] and offers [choice], keeps it
     * in [answers] and shows the job as running.
     */
    override suspend fun resolve(
        id: JobId,
        conflict: ConflictId,
        choice: ConflictChoice,
        applyToAll: Boolean,
    ): Boolean {
        val state = states.value.firstOrNull { it.id == id && it.status == JobStatus.WaitingForConflict }
        val asked = state?.conflict?.takeIf { it.id == conflict && choice in it.details.choices }
        if (asked == null) return false
        answers += Answer(id, conflict, choice, applyToAll)
        setState(state.copy(status = JobStatus.Running, conflict = null))
        return true
    }

    override suspend fun cancel(id: JobId) = move(id, JobStatus.Cancelled) { !it.isFinished }

    /** The job [undoable] answers with; [undo] takes it, once. */
    var lastUndoable: UndoableJob? = null

    override suspend fun undoable(): UndoableJob? = lastUndoable

    /** Queues a [JobKind.Undo] for the last undoable job, or for one that is not finished, which it cancels. */
    override suspend fun undo(id: JobId): EnqueueResult? {
        val running = states.value.firstOrNull { it.id == id && !it.status.isFinished && it.kind.isUndoable }
        if (running == null && lastUndoable?.id != id) return null
        cancel(id)
        val roots = running?.roots ?: listOf(FsPath.root(VolumeId("undo")))
        return enqueue(JobRequest(JobKind.Undo, roots)).also { if (it is EnqueueResult.Accepted) lastUndoable = null }
    }

    override suspend fun markFailuresSeen(ids: Set<JobId>) =
        states.update { list ->
            list.map { if (it.id in ids && it.hasFailures) it.copy(failureSeen = true) else it }
        }

    override suspend fun clearFinished() = states.update { list -> list.filterNot { it.status.isFinished } }

    /** Replaces the state of job [state].id, as a runner would. */
    fun setState(state: JobState) = states.update { list -> list.map { if (it.id == state.id) state else it } }

    private fun move(
        id: JobId,
        to: JobStatus,
        allowed: (JobStatus) -> Boolean,
    ) = states.update { list -> list.map { if (it.id == id && allowed(it.status)) it.copy(status = to) else it } }

    /** One call of [resolve] that was taken. */
    data class Answer(
        val job: JobId,
        val conflict: ConflictId,
        val choice: ConflictChoice,
        val applyToAll: Boolean,
    )
}
