package io.github.ctorres345.hemisphere.core.domain.jobs

import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlin.time.ComparableTimeMark
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.TimeSource

/** The speed of each running job over its last seconds, so one slow chunk does not make it jump. */
internal class JobSpeeds(
    private val time: TimeSource.WithComparableMarks,
) {
    private class Sample(
        val at: ComparableTimeMark,
        val bytes: Long,
    )

    private val samples = mutableMapOf<JobId, ArrayDeque<Sample>>()

    /** Bytes per second of each running job that has run long enough to tell. Call it once per update. */
    fun update(jobs: List<JobState>): Map<JobId, Long> {
        val running = jobs.filter { it.status == JobStatus.Running }
        samples.keys.retainAll(running.mapTo(mutableSetOf()) { it.id })
        val now = time.markNow()
        return buildMap {
            running.forEach { job -> speed(job, now)?.let { put(job.id, it) } }
        }
    }

    private fun speed(
        job: JobState,
        now: ComparableTimeMark,
    ): Long? {
        val seen = samples.getOrPut(job.id) { ArrayDeque() }
        val bytes = job.progress.bytesDone
        val fileStartedOver = seen.isNotEmpty() && bytes < seen.last().bytes
        if (fileStartedOver) seen.clear()
        seen += Sample(now, bytes)
        while (now - seen[0].at > WINDOW && seen.size > 2) seen.removeFirst()
        val elapsed = now - seen.first().at
        if (elapsed < SHORTEST) return null
        return ((bytes - seen.first().bytes) / elapsed.toDouble(DurationUnit.SECONDS)).toLong().takeIf { it > 0 }
    }

    private companion object {
        val WINDOW = 5.seconds
        val SHORTEST = 1.seconds
    }
}
