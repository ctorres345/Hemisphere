package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.JobProgress

/** Null when there is nothing to say: no job is active, and the user has seen every failure. */
internal fun chipOf(
    active: List<ObservedJob>,
    finished: List<ObservedJob>,
): ChipState? {
    val failed = finished.filter { it.isNewFailure }
    if (active.isEmpty() && failed.isEmpty()) return null
    return ChipState(
        jobs = active.size,
        percent = active.map { it.state.progress }.percentOfCountedJobs(),
        waiting = active.any { it.question() != null },
        failed = failed.size,
        failure = failed.map { it.failure }.distinct().singleOrNull(),
    )
}

/** Whether this job, or some of its items, failed and the user has not seen that yet. */
internal val ObservedJob.isNewFailure: Boolean
    get() = state.hasFailures && !state.failureSeen

private fun List<JobProgress>.percentOfCountedJobs(): Int? {
    val withBytes = filter { (it.bytesTotal ?: 0) > 0 }
    val withItems = filter { it.itemsTotal != null }
    return JobProgress(
        itemsDone = withItems.sumOf { it.itemsDone },
        itemsTotal = withItems.sumOf { it.itemsTotal ?: 0 },
        bytesDone = withBytes.sumOf { it.bytesDone },
        bytesTotal = withBytes.sumOf { it.bytesTotal ?: 0 },
    ).percent
}
