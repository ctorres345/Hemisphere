package io.github.ctorres345.hemisphere.jobs

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.runBlocking

private val home = FsPath.root(VolumeId("primary"), caseInsensitive = true, idAddressed = false)

/** Queues a job and moves it to [status], as the real queue would. */
internal fun FakeJobQueue.add(
    kind: JobKind = JobKind.Copy,
    status: JobStatus = JobStatus.Running,
): JobId =
    runBlocking {
        val id = (enqueue(JobRequest(kind, listOf(home.child("a")))) as EnqueueResult.Accepted).id
        if (status != JobStatus.Queued) set(id, status)
        id
    }

internal fun FakeJobQueue.set(
    id: JobId,
    status: JobStatus,
    progress: JobProgress = JobProgress(),
) = setState(observe().value.first { it.id == id }.copy(status = status, progress = progress))

internal fun JobQueue.statusOf(id: JobId): JobStatus = observe().value.first { it.id == id }.status

/** Records the order of the pauses. */
internal class PauseRecorder(
    private val queue: FakeJobQueue,
) : JobQueue by queue {
    val paused = mutableListOf<JobId>()

    override suspend fun pause(id: JobId) {
        paused += id
        queue.pause(id)
    }
}
