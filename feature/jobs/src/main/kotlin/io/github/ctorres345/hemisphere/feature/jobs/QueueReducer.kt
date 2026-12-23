package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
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
            state.copy(sheetOpen = false, changeFailed = false, question = null, startOn = null)
        }

        is QueueResult.ChangeEnded -> {
            state.copy(changeFailed = !result.saved)
        }

        is QueueResult.QuestionShown -> {
            state.withSheet(result.id)
        }

        QueueResult.QuestionLeft -> {
            state.copy(question = null, changeFailed = false)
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
    )

/** An answered job is shown as running at once, so its question is not offered again until the next sample. */
private fun QueueUiState.withAnswer(answer: QueueResult.Answered): QueueUiState {
    val closed = copy(question = question?.takeIf { it.conflict.id != answer.conflict }, changeFailed = false)
    if (!answer.taken) return closed
    return closed.withJobs(
        (finished.asReversed() + active).map { job ->
            if (job.question()?.conflict?.id == answer.conflict) {
                job.copy(state = job.state.copy(status = JobStatus.Running, conflict = null))
            } else {
                job
            }
        },
    )
}

private fun QueueUiState.withJobs(jobs: List<ObservedJob>): QueueUiState {
    val (finished, active) = jobs.partition { it.state.status.isFinished }
    val percent = active.map { it.state.progress }.percentOfCountedJobs()
    val asked = active.mapNotNull { it.question() }
    return copy(
        active = active,
        finished = finished.asReversed(),
        chip = if (active.isEmpty()) null else ChipState(active.size, percent, waiting = asked.isNotEmpty()),
        question =
            if (loaded) {
                question?.takeIf { open -> asked.any { it.conflict.id == open.conflict.id } }
            } else {
                asked.firstOrNull { it.job.id == startOn }
            },
        announced = news(jobs) ?: announced?.takeIf { said -> jobs.any { it.isStillAt(said) } },
        loaded = true,
    )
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
