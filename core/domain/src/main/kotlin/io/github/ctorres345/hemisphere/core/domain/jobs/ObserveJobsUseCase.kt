package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.failure
import io.github.ctorres345.hemisphere.core.jobs.needsCard
import io.github.ctorres345.hemisphere.core.jobs.needsPassword
import io.github.ctorres345.hemisphere.core.jobs.needsSpace
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.transformLatest
import javax.inject.Inject
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * Streams every saved job, oldest first, with its speed and time left. The first list holds the jobs of earlier
 * runs of the app. A copy reports each chunk, so
 * updates are sampled to 4 per second; the last one of a run always arrives. A copy that stalls reports
 * nothing, so its speed is worked out again every second until there is none. An unchanged job stays the same
 * instance, so its row is not drawn again. A job that ends sooner than
 * one sample is only ever seen finished, so a quick rename does not make the progress chip flash.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ObserveJobsUseCase internal constructor(
    private val jobs: JobQueue,
    private val time: TimeSource.WithComparableMarks,
) {
    @Inject
    constructor(jobs: JobQueue) : this(jobs, TimeSource.Monotonic)

    operator fun invoke(): Flow<List<ObservedJob>> =
        flow {
            jobs.awaitSavedJobs()
            val speeds = JobSpeeds(time)
            emitAll(
                latestAfterEachSample()
                    .repeatedWhileRunning()
                    .map { states -> observed(states, speeds) }
                    .keepingUnchangedInstances()
                    .distinctUntilChanged(),
            )
        }

    private fun latestAfterEachSample(): Flow<List<JobState>> =
        jobs
            .observe()
            .map {
                delay(SAMPLE)
                jobs.observe().value
            }.distinctUntilChanged()

    private fun Flow<List<JobState>>.repeatedWhileRunning(): Flow<List<JobState>> =
        transformLatest { states ->
            emit(states)
            while (states.any { it.status == JobStatus.Running }) {
                delay(STALL_CHECK)
                emit(states)
            }
        }

    private fun Flow<List<ObservedJob>>.keepingUnchangedInstances(): Flow<List<ObservedJob>> =
        flow {
            var last = emptyMap<ObservedJob, ObservedJob>()
            collect { jobs ->
                val kept = jobs.map { last[it] ?: it }
                last = kept.associateBy { it }
                emit(kept)
            }
        }

    private fun observed(
        states: List<JobState>,
        speeds: JobSpeeds,
    ): List<ObservedJob> {
        val speedOf = speeds.update(states)
        return states.map { state ->
            val speed = speedOf[state.id]
            val left = state.progress.bytesTotal?.let { (it - state.progress.bytesDone).coerceAtLeast(0) }
            ObservedJob(
                state = state,
                need = state.need(),
                failure = state.failure,
                bytesPerSecond = speed,
                timeLeft = if (speed != null && left != null) (left / speed).seconds else null,
            )
        }
    }

    private fun JobState.need(): JobNeed? =
        when {
            needsCard -> if (needsVolumeConfirmation) JobNeed.CardConfirmation else JobNeed.Card
            needsSpace -> JobNeed.Space
            needsPassword -> JobNeed.Password
            else -> null
        }

    private companion object {
        val SAMPLE = 250.milliseconds
        val STALL_CHECK = 1.seconds
    }
}
