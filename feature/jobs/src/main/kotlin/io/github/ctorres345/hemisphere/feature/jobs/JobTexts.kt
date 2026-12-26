package io.github.ctorres345.hemisphere.feature.jobs

import android.content.Context
import android.text.BidiFormatter
import android.text.format.Formatter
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
        FsError.Damaged -> R.string.queue_error_damaged
        FsError.PasswordNeeded -> R.string.queue_error_password_needed
        FsError.Unsafe -> R.string.queue_error_unsafe
        FsError.Unsupported -> R.string.queue_error_unsupported
        else -> R.string.queue_error_generic
    }

/** What TalkBack says when the job starts, ends or needs the user. */
internal fun ObservedJob.announcement(context: Context): String {
    val title = state.title(context)
    val news = if (state.hasFailures) state.allThatFailed(context) else needText?.let(context::getString)
    return if (news == null) title else context.getString(R.string.queue_announcement, title, news)
}

/** [failedText], and the originals left behind when that does not say them. */
private fun JobState.allThatFailed(context: Context): String {
    val failed = failedText(context)
    val isSaid = originalsKept == 0 || hasOnlyKeptOriginals
    return if (isSaid) {
        failed
    } else {
        context.resources.getQuantityString(R.plurals.queue_label_kept, originalsKept, originalsKept, failed)
    }
}

/** "Failed"; when the job did the rest, "3 items failed" or, after a move, "3 originals not deleted". */
internal fun JobState.failedText(context: Context): String =
    when {
        status == JobStatus.Failed -> context.getString(R.string.queue_failed)
        hasOnlyKeptOriginals -> keptText(context)
        else -> context.resources.getQuantityString(R.plurals.queue_items_failed, itemsFailed, itemsFailed)
    }

internal fun JobState.keptText(context: Context): String =
    context.resources.getQuantityString(R.plurals.queue_originals_kept, originalsKept, originalsKept)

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

/**
 * "ROMs › Backups", or null for a job that writes into no folder, or whose folder is a whole volume. An archive is
 * extracted beside itself, so there is nothing to say.
 */
private fun JobState.fromTo(context: Context): String? {
    val from = roots.firstOrNull()?.parent()?.name
    val to = destination?.name
    val isTold = kind != JobKind.Restore && kind != JobKind.Extract
    if (from == null || to == null || !isTold) return null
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

internal fun String.isolated(): String = BidiFormatter.getInstance().unicodeWrap(this)

private const val SHORTEST_LEFT = 1L
private const val MINUTE = 60
private const val HOUR = 60
