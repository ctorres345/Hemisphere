package io.github.ctorres345.hemisphere.feature.jobs

import android.content.Context
import android.text.BidiFormatter
import android.text.format.Formatter
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import io.github.ctorres345.hemisphere.core.domain.jobs.JobNeed
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlin.time.Duration
import kotlin.time.DurationUnit

/** "Copying 3 items to ROMs"; once done, "Copied 3 items to ROMs". */
internal fun JobState.title(context: Context): String {
    if (roots.isEmpty()) return context.getString(R.string.queue_unknown)
    return when (val words = if (status == JobStatus.Done) kind.doneWords() else kind.liveWords()) {
        is TitleWords.Plain -> {
            context.getString(words.text)
        }

        is TitleWords.Named -> {
            context.getString(
                words.text,
                roots
                    .first()
                    .name
                    .orEmpty()
                    .isolated(),
            )
        }

        is TitleWords.Counted -> {
            words.text(context, roots.size, destination?.name)
        }
    }
}

private fun TitleWords.Counted.text(
    context: Context,
    count: Int,
    folder: String?,
): String =
    if (toFolder != null && folder != null) {
        context.resources.getQuantityString(toFolder, count, count, folder.isolated())
    } else {
        context.resources.getQuantityString(plain, count, count)
    }

private sealed interface TitleWords {
    /** How many items, and with [toFolder] where they go. */
    data class Counted(
        @param:PluralsRes val plain: Int,
        @param:PluralsRes val toFolder: Int? = null,
    ) : TitleWords

    /** The name of the one entry. */
    data class Named(
        @param:StringRes val text: Int,
    ) : TitleWords

    /** Neither: the job's roots do not say what it works on. */
    data class Plain(
        @param:StringRes val text: Int,
    ) : TitleWords
}

private fun JobKind.liveWords(): TitleWords =
    when (this) {
        JobKind.Copy -> TitleWords.Counted(R.plurals.queue_copy, R.plurals.queue_copy_to)
        JobKind.Move -> TitleWords.Counted(R.plurals.queue_move, R.plurals.queue_move_to)
        JobKind.Trash -> TitleWords.Counted(R.plurals.queue_trash)
        JobKind.Delete -> TitleWords.Counted(R.plurals.queue_delete)
        JobKind.Restore -> TitleWords.Counted(R.plurals.queue_restore)
        JobKind.DeleteFromTrash -> TitleWords.Plain(R.string.queue_delete_trash)
        JobKind.Rename -> TitleWords.Named(R.string.queue_rename)
        JobKind.CreateFolder -> TitleWords.Named(R.string.queue_create)
        JobKind.Undo, JobKind.UndoNewFolder -> TitleWords.Plain(R.string.queue_undo)
    }

private fun JobKind.doneWords(): TitleWords =
    when (this) {
        JobKind.Copy -> TitleWords.Counted(R.plurals.queue_copy_done, R.plurals.queue_copy_done_to)
        JobKind.Move -> TitleWords.Counted(R.plurals.queue_move_done, R.plurals.queue_move_done_to)
        JobKind.Trash -> TitleWords.Counted(R.plurals.queue_trash_done)
        JobKind.Delete -> TitleWords.Counted(R.plurals.queue_delete_done)
        JobKind.Restore -> TitleWords.Counted(R.plurals.queue_restore_done)
        JobKind.DeleteFromTrash -> TitleWords.Plain(R.string.queue_delete_trash_done)
        JobKind.Rename -> TitleWords.Named(R.string.queue_rename_done)
        JobKind.CreateFolder -> TitleWords.Named(R.string.queue_create_done)
        JobKind.Undo, JobKind.UndoNewFolder -> TitleWords.Plain(R.string.queue_undo_done)
    }

/** Why a job failed, in words; null is an error with no words of its own. */
@StringRes
internal fun FsError?.messageRes(): Int =
    when (this) {
        FsError.NotFound -> R.string.queue_error_not_found
        FsError.AccessDenied -> R.string.queue_error_access_denied
        FsError.NoSpace -> R.string.queue_error_no_space
        FsError.AlreadyExists -> R.string.queue_error_already_exists
        FsError.ReadOnly -> R.string.queue_error_read_only
        FsError.VolumeUnavailable -> R.string.queue_error_volume_unavailable
        FsError.FileTooLarge -> R.string.queue_error_file_too_large
        else -> R.string.queue_error_generic
    }

/** What TalkBack says when the job starts, ends or needs the user. */
internal fun ObservedJob.announcement(context: Context): String {
    val title = state.title(context)
    val state = if (state.status == JobStatus.Failed) R.string.queue_failed else needText
    return if (state == null) title else context.getString(R.string.queue_announcement, title, context.getString(state))
}

/** What the job waits for from the user, or null. */
@get:StringRes
internal val ObservedJob.needText: Int?
    get() =
        when (need) {
            JobNeed.Card, JobNeed.CardConfirmation -> R.string.queue_needs_card
            JobNeed.Space -> R.string.queue_needs_space
            null -> R.string.queue_waiting_answer.takeIf { state.status == JobStatus.WaitingForConflict }
        }

/** The line under a job: how far it is, then its speed and time left, or where it copies from and to. */
internal fun ObservedJob.details(context: Context): String {
    val progress = state.progress
    val known = if (progress.percent == null) emptyList() else progress.amount(context)
    val parts =
        when (state.status) {
            JobStatus.Queued -> {
                listOf(context.getString(R.string.queue_queued)) + known + state.fromTo(context)
            }

            JobStatus.Running -> {
                progress.amount(context) +
                    listOf(
                        bytesPerSecond?.let {
                            context.getString(R.string.queue_speed, Formatter.formatShortFileSize(context, it))
                        },
                        timeLeft?.text(context),
                    )
            }

            JobStatus.Paused -> {
                known + context.getString(R.string.queue_paused)
            }

            JobStatus.WaitingForConflict -> {
                progress.amount(context)
            }

            JobStatus.Done, JobStatus.Failed, JobStatus.Cancelled -> {
                val size = progress.bytesDone.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) }
                listOf(size, state.fromTo(context))
            }
        }
    return parts.filterNotNull().joinToString(context.getString(R.string.queue_separator))
}

/** "ROMs › Backups", or null for a job that writes into no folder, or whose folder is a whole volume. */
private fun JobState.fromTo(context: Context): String? {
    val from = roots.firstOrNull()?.parent()?.name
    val to = destination?.name
    if (from == null || to == null || kind == JobKind.Restore) return null
    return context.getString(R.string.queue_from_to, from.isolated(), to.isolated())
}

private fun JobProgress.amount(context: Context): List<String> {
    val percent = percent ?: return listOf(context.getString(R.string.queue_counting))
    val bytes = bytesTotal ?: 0
    val items = itemsTotal ?: 0
    val amount =
        if (bytes > 0) {
            context.getString(
                R.string.queue_bytes,
                Formatter.formatShortFileSize(context, bytesDone),
                Formatter.formatShortFileSize(context, bytes),
            )
        } else {
            context.resources.getQuantityString(R.plurals.queue_items, items.toInt(), itemsDone, items)
        }
    return listOf(amount, context.getString(R.string.queue_percent, percent))
}

private fun Duration.text(context: Context): String {
    val seconds = toLong(DurationUnit.SECONDS).coerceAtLeast(SHORTEST_LEFT)
    val minutes = (seconds + MINUTE - 1) / MINUTE
    return when {
        seconds < MINUTE -> context.getString(R.string.queue_left_seconds, seconds)
        minutes < HOUR -> context.getString(R.string.queue_left_minutes, minutes)
        else -> context.getString(R.string.queue_left_hours, minutes / HOUR, minutes % HOUR)
    }
}

private fun String.isolated(): String = BidiFormatter.getInstance().unicodeWrap(this)

private const val SHORTEST_LEFT = 1L
private const val MINUTE = 60
private const val HOUR = 60
