package io.github.ctorres345.hemisphere.feature.jobs

import io.github.ctorres345.hemisphere.core.domain.jobs.JobNeed
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.ConflictDetails
import io.github.ctorres345.hemisphere.core.model.ConflictId
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobConflict
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.model.VolumeId
import java.time.Instant
import kotlin.time.Duration.Companion.seconds

/** The jobs of the prototype's "Queue sheet" artboard, and the states it does not draw. */
internal object JobSamples {
    private const val MB = 1_000_000L
    val OLD: Instant = Instant.parse("2026-10-28T09:15:00Z")
    val NEW: Instant = Instant.parse("2026-11-02T18:40:00Z")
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
            job(4, JobKind.Copy, JobStatus.WaitingForConflict, items = 5, bytes(10, 100))
                .copy(conflict = JobConflict(ConflictId(40), onto(file(8_400_000, NEW), file(8_100_000, OLD)))),
        )
    val needsCard = paused.copy(state = paused.state.copy(id = JobId(5)), need = JobNeed.Card)
    val confirmCard =
        ObservedJob(
            job(6, JobKind.Move, JobStatus.Paused, items = 6, bytes(60, 240)),
            need = JobNeed.CardConfirmation,
        )
    val needsPassword =
        ObservedJob(
            job(14, JobKind.Extract, JobStatus.Paused, items = 1).copy(roots = listOf(roms.child("Saves 2026.zip"))),
            need = JobNeed.Password,
        )
    val done =
        ObservedJob(job(7, JobKind.Copy, JobStatus.Done, items = 12, bytes(340, 340)))
    val failed =
        ObservedJob(
            job(8, JobKind.Trash, JobStatus.Failed, items = 1).copy(destination = null),
            failure = FsError.AccessDenied,
        )
    val failedCopy =
        ObservedJob(job(10, JobKind.Copy, JobStatus.Failed, items = 3), failure = FsError.NoSpace)
    val partlyFailed =
        ObservedJob(
            job(12, JobKind.Copy, JobStatus.Done, items = 5, bytes(80, 80)).copy(itemsFailed = 2),
            failure = FsError.AccessDenied,
        )
    val keptOriginals =
        ObservedJob(
            job(13, JobKind.Move, JobStatus.Done, items = 3, bytes(80, 80)).copy(originalsKept = 3),
            failure = FsError.ReadOnly,
        )
    val cancelled = ObservedJob(job(9, JobKind.Move, JobStatus.Cancelled, items = 4))

    /** A file or folder that comes in onto [existing], under one name. */
    fun onto(
        incoming: ConflictSide,
        existing: ConflictSide?,
        permanent: Boolean = false,
    ): ConflictDetails {
        val folder = incoming.kind == Entry.Kind.Folder
        val name = if (folder) "GBA" else "Pocket Racer Turbo (USA).gba"
        return ConflictDetails(
            source = roms.child(name),
            target = backups.child(name),
            incoming = incoming,
            existing = existing,
            canReplace = !folder && existing?.kind == Entry.Kind.File,
            permanent = permanent,
            keepBothName = if (folder) "GBA (2)" else "Pocket Racer Turbo (USA) (2).gba",
        )
    }

    fun file(
        size: Long,
        modified: Instant,
    ) = ConflictSide(Entry.Kind.File, size, modified)

    fun folder(modified: Instant) = ConflictSide(Entry.Kind.Folder, modified = modified)

    /** The [waiting] job, asking about [details]. */
    fun asking(
        details: ConflictDetails,
        conflict: Long = 40,
    ) = waiting.copy(state = waiting.state.copy(conflict = JobConflict(ConflictId(conflict), details)))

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
