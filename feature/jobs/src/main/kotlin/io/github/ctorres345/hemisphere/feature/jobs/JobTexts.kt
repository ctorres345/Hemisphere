package io.github.ctorres345.hemisphere.feature.jobs

import android.content.Context
import android.text.BidiFormatter
import android.text.format.Formatter
import androidx.annotation.StringRes
import io.github.ctorres345.hemisphere.core.domain.jobs.JobNeed
import io.github.ctorres345.hemisphere.core.domain.jobs.ObservedJob
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlin.time.Duration
import kotlin.time.DurationUnit

/** What TalkBack says when the job starts, ends or needs the user. */
internal fun ObservedJob.announcement(context: Context): String {
    val title = state.title(context)
    val news =
        when {
            state.hasFailures -> state.unreadText(context) ?: state.allThatFailed(context)
            else -> needText?.let(context::getString)
        }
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

/** "Could not read notes.txt": the file that a zip was not made for. Null for any other job or failure. */
internal fun JobState.unreadText(context: Context): String? {
    val unread = currentItem?.name.takeIf { kind == JobKind.Compress && status == JobStatus.Failed }
    return unread?.let { context.getString(R.string.queue_error_unread, it.isolated()) }
}

internal fun JobState.keptText(context: Context): String =
    context.resources.getQuantityString(R.plurals.queue_originals_kept, originalsKept, originalsKept)

/** What the job waits for from the user, or null. */
@get:StringRes
internal val ObservedJob.needText: Int?
    get() =
        when (need) {
            JobNeed.Card -> R.string.queue_needs_card
            JobNeed.CardConfirmation -> R.string.queue_same_card
            JobNeed.Space -> R.string.queue_needs_space
            JobNeed.Password -> R.string.queue_needs_password
            null -> R.string.queue_waiting_answer.takeIf { state.status == JobStatus.WaitingForConflict }
        }

/** The line under a job's bar. Each fact has its own place: at the [start], in the [middle] and at the [end]. */
internal data class JobLine(
    val start: String?,
    val middle: String? = null,
    val end: String? = null,
)

/** How far an active job is, then its speed and the time left, or why it does not go on. */
internal fun ObservedJob.line(context: Context): JobLine {
    val amount = state.progress.amount(context)
    val counting = context.getString(R.string.queue_counting)
    return when (state.status) {
        JobStatus.Running -> {
            JobLine(
                start = amount ?: counting,
                middle =
                    bytesPerSecond?.let {
                        context.getString(R.string.queue_speed, Formatter.formatShortFileSize(context, it))
                    },
                end = timeLeft?.text(context),
            )
        }

        JobStatus.WaitingForConflict -> {
            JobLine(start = amount ?: counting)
        }

        else -> {
            val still =
                when {
                    // What it needs is said under the line.
                    need != null -> null

                    state.status == JobStatus.Queued -> context.getString(R.string.queue_queued)

                    else -> context.getString(R.string.queue_paused)
                }
            if (amount == null) JobLine(start = still) else JobLine(start = amount, end = still)
        }
    }
}

/** What stands beside the title of a job that ended: that it was cancelled, or how much it did. */
internal fun JobState.endText(context: Context): String? =
    when {
        status == JobStatus.Cancelled -> context.getString(R.string.queue_cancelled)
        progress.bytesDone > 0 -> Formatter.formatShortFileSize(context, progress.bytesDone)
        else -> null
    }

/** "553 MB of 1.2 GB", or in items when there are no bytes to count; null while the files are still counted. */
private fun JobProgress.amount(context: Context): String? {
    if (percent == null) return null
    val bytes = bytesTotal ?: 0
    val items = itemsTotal ?: 0
    return if (bytes > 0) {
        context.getString(
            R.string.queue_bytes,
            Formatter.formatShortFileSize(context, bytesDone),
            Formatter.formatShortFileSize(context, bytes),
        )
    } else {
        context.resources.getQuantityString(R.plurals.queue_items, items.toInt(), itemsDone, items)
    }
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
