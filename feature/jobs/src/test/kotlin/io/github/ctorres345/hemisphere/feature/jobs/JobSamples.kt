package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.JobNeed
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlin.time.Duration.Companion.seconds

/** The jobs of the prototype's "Queue sheet" artboard, and the states it does not draw. */
internal object JobSamples {
    private const val MB = 1_000_000L
    private val roms = FsPath.root(VolumeId("primary")).child("Download").child("ROMs")
    private val backups = FsPath.root(VolumeId("sd")).child("Backups")

    val running =
        ObservedJob(
            state = job(1, JobKind.Copy, JobStatus.Running, items = 3, bytes(553, 1_202)),
            bytesPerSecond = 18 * MB,
            timeLeft = 36.seconds,
        )
    val queued = ObservedJob(job(2, JobKind.Move, JobStatus.Queued, items = 1))
    val paused = ObservedJob(job(3, JobKind.Move, JobStatus.Paused, items = 2, bytes(60, 240)))
    val waiting =
        ObservedJob(
            job(4, JobKind.Copy, JobStatus.WaitingForConflict, items = 5, bytes(10, 100)),
        )
    val needsCard = paused.copy(state = paused.state.copy(id = JobId(5)), need = JobNeed.Card)
    val confirmCard =
        ObservedJob(
            job(6, JobKind.Move, JobStatus.Paused, items = 6, bytes(60, 240)),
            need = JobNeed.CardConfirmation,
        )
    val done =
        ObservedJob(job(7, JobKind.Copy, JobStatus.Done, items = 12, bytes(340, 340)))
    val failed =
        ObservedJob(
            job(8, JobKind.Trash, JobStatus.Failed, items = 1).copy(destination = null),
            failure = FsError.AccessDenied,
        )
    val cancelled = ObservedJob(job(9, JobKind.Move, JobStatus.Cancelled, items = 4))

    fun job(
        id: Long,
        kind: JobKind,
        status: JobStatus,
        items: Int = 1,
        bytes: JobProgress = JobProgress(),
    ) = JobState(
        id = JobId(id),
        kind = kind,
        status = status,
        progress = bytes,
        roots = List(items) { roms.child("game$it.gba") },
        destination = backups,
    )

    /** [done] of [total] megabytes. */
    fun bytes(
        done: Long,
        total: Long,
    ) = JobProgress(bytesDone = done * MB, bytesTotal = total * MB)

    /** The state the reducer makes of [jobs]. */
    fun state(vararg jobs: ObservedJob): QueueUiState =
        reduce(QueueUiState(sheetOpen = true), QueueResult.JobsLoaded(jobs.toList()))
}
