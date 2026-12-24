package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobStatus

/** The only place [QueueUiState] changes. Pure: no I/O, no coroutines, no clock. */
fun reduce(
    state: QueueUiState,
    result: QueueResult,
): QueueUiState =
    when (result) {
        is QueueResult.JobsLoaded -> {
            state.withJobs(result.jobs)
        }

        QueueResult.SheetOpened -> {
            state.withSheet(
                state.active
                    .firstOrNull { it.question() != null }
                    ?.state
                    ?.id,
            )
        }

        QueueResult.SheetClosed -> {
            state
                .copy(sheetOpen = false, changeFailed = false, question = null, startOn = null, following = null)
                .withFailuresSeen()
        }

        is QueueResult.ChangeEnded -> {
            state.copy(changeFailed = !result.saved, following = null)
        }

        is QueueResult.QuestionShown -> {
            state.withSheet(result.id)
        }

        QueueResult.QuestionLeft -> {
            state.copy(question = null, changeFailed = false, following = null)
        }

        is QueueResult.ApplyToAllSet -> {
            state.copy(question = state.question?.copy(applyToAll = result.on))
        }

        is QueueResult.Answered -> {
            state.withAnswer(result)
        }
    }

/** Opens the queue sheet, with what job [id] asks over it. Before the jobs are loaded [withJobs] adds the question. */
private fun QueueUiState.withSheet(id: JobId?): QueueUiState =
    copy(
        sheetOpen = true,
        changeFailed = false,
        question = active.firstOrNull { it.state.id == id }?.question(),
        startOn = id,
        following = null,
    )

/** The answered job's next question takes the place of this one, as in the prototype. */
private fun QueueUiState.withAnswer(answer: QueueResult.Answered): QueueUiState {
    val onScreen = question?.takeIf { it.conflict.id == answer.conflict }
    val closed = copy(question = question.takeIf { onScreen == null }, changeFailed = false)
    if (!answer.taken) return closed
    return closed
        .copy(answered = answer.conflict, following = onScreen?.job?.id)
        .withJobs(finished.asReversed() + active)
}

private fun QueueUiState.withJobs(read: List<ObservedJob>): QueueUiState {
    val jobs = read.map { it.withoutAnswered(answered) }
    val (finished, active) = jobs.partition { it.state.status.isFinished }
    val asked = active.mapNotNull { it.question() }
    val open = question?.takeIf { open -> asked.any { it.conflict.id == open.conflict.id } }
    val opensItself = if (loaded) following else startOn
    val shown = open ?: asked.firstOrNull { it.job.id == opensItself }
    return copy(
        active = active,
        finished = finished.asReversed(),
        chip = chipOf(active, finished),
        question = shown,
        following = following.takeIf { shown == null },
        announced = news(jobs) ?: announced?.takeIf { said -> jobs.any { it.isStillAt(said) } },
        loaded = true,
    )
}

/** Null when there is nothing to say: no job is active, and the user has seen every failure. */
private fun chipOf(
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

/** The queue sheet showed the failures, so the chip stops saying them. */
private fun QueueUiState.withFailuresSeen(): QueueUiState {
    val seen = finished.map { if (it.isNewFailure) it.copy(state = it.state.copy(failureSeen = true)) else it }
    return copy(finished = seen, chip = chipOf(active, seen))
}

/** Whether this job failed and the user has not seen that yet. */
internal val ObservedJob.isNewFailure: Boolean
    get() = state.status == JobStatus.Failed && !state.failureSeen

/** An answered question is never offered again, also when a list read before the answer still has it. */
private fun ObservedJob.withoutAnswered(answered: ConflictId?): ObservedJob =
    if (answered != null && question()?.conflict?.id == answered) {
        copy(state = state.copy(status = JobStatus.Running, conflict = null))
    } else {
        this
    }

/** The job whose step TalkBack should say, one that failed or needs the user first; null when there is none. */
private fun QueueUiState.news(jobs: List<ObservedJob>): ObservedJob? {
    if (!loaded) return null
    val before = (active + finished).associate { it.state.id to it.announcedStep }
    val news =
        jobs.filter {
            val known = before[it.state.id]
            when (it.announcedStep) {
                AnnouncedStep.Start -> known == null
                AnnouncedStep.NeedsUser, AnnouncedStep.Done, AnnouncedStep.Failed -> it.announcedStep != known
                AnnouncedStep.None -> false
            }
        }
    return news.lastOrNull { it.announcedStep.isUrgent } ?: news.lastOrNull()
}

private fun ObservedJob.isStillAt(said: ObservedJob): Boolean =
    state.id == said.state.id && announcedStep == said.announcedStep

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
