package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobStatus

/** The only place [QueueUiState] changes. Pure: no I/O, no coroutines, no clock. */
fun reduce(
    state: QueueUiState,
    result: QueueResult,
): QueueUiState =
    when (result) {
        is QueueResult.JobsLoaded -> state.withJobs(result.jobs)
        QueueResult.SheetOpened -> state.copy(sheetOpen = true, changeFailed = false)
        QueueResult.SheetClosed -> state.copy(sheetOpen = false, changeFailed = false)
        is QueueResult.ChangeEnded -> state.copy(changeFailed = !result.saved)
    }

private fun QueueUiState.withJobs(jobs: List<ObservedJob>): QueueUiState {
    val (finished, active) = jobs.partition { it.state.status.isFinished }
    val percent = active.map { it.state.progress }.percentOfCountedJobs()
    return copy(
        active = active,
        finished = finished.asReversed(),
        chip = if (active.isEmpty()) null else ChipState(active.size, percent),
        announced = news(jobs) ?: announced?.takeIf { said -> jobs.any { it.state.id == said.state.id } },
    )
}

/**
 * The job whose step TalkBack should say, one that failed or needs the user first; null when there is none.
 * A job first seen paused or ended is an old one that the queue has just loaded, so it is not news.
 */
private fun QueueUiState.news(jobs: List<ObservedJob>): ObservedJob? {
    val before = (active + finished).associate { it.state.id to it.announcedStep }
    val news =
        jobs.filter {
            val known = before[it.state.id]
            when (it.announcedStep) {
                AnnouncedStep.Start -> {
                    known == null && it.state.status != JobStatus.Paused
                }

                AnnouncedStep.NeedsUser, AnnouncedStep.Done, AnnouncedStep.Failed -> {
                    known != null &&
                        it.announcedStep != known
                }

                AnnouncedStep.None -> {
                    false
                }
            }
        }
    return news.lastOrNull { it.announcedStep.isUrgent } ?: news.lastOrNull()
}

private enum class AnnouncedStep(
    val isUrgent: Boolean = false,
) {
    Start,
    NeedsUser(isUrgent = true),
    Done,
    Failed(isUrgent = true),
    None,
}

private val ObservedJob.announcedStep: AnnouncedStep
    get() =
        when (state.status) {
            JobStatus.Done -> {
                AnnouncedStep.Done
            }

            JobStatus.Failed -> {
                AnnouncedStep.Failed
            }

            JobStatus.Cancelled -> {
                AnnouncedStep.None
            }

            JobStatus.WaitingForConflict -> {
                AnnouncedStep.NeedsUser
            }

            JobStatus.Queued, JobStatus.Running, JobStatus.Paused -> {
                if (need != null) AnnouncedStep.NeedsUser else AnnouncedStep.Start
            }
        }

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
