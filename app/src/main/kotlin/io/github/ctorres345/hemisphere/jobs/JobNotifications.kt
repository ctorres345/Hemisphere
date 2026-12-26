package io.github.ctorres345.hemisphere.jobs

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.text.format.Formatter
import androidx.annotation.StringRes
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.getSystemService
import androidx.core.net.toUri
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ctorres345.hemisphere.MainActivity
import io.github.ctorres345.hemisphere.R
import io.github.ctorres345.hemisphere.core.jobs.keepsAppAlive
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import javax.inject.Inject
import javax.inject.Singleton

/** Why the long jobs were paused without the user asking. */
enum class JobNotice(
    @param:StringRes val text: Int,
) {
    TimeLimit(R.string.job_notice_time_limit),
    NotAllowed(R.string.job_notice_not_allowed),
}

/**
 * The job notifications. Nothing depends on them: without the Android 13+ permission the system drops
 * them, and the jobs run the same.
 */
@Singleton
class JobNotifications
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) {
        private val manager = checkNotNull(context.getSystemService<NotificationManager>())

        /**
         * The jobs the user paused from the notification, and whether "Paused" is shown for them yet. It
         * starts with the ones an earlier process left on screen.
         */
        private val pausedHere: MutableMap<JobId, Boolean> by lazy {
            manager.activeNotifications
                .filter { it.id == PAUSED_ID }
                .mapNotNull { it.tag?.toLongOrNull() }
                .associateTo(mutableMapOf()) { JobId(it) to true }
        }

        /** Progress, and what the user paused: no sound. */
        private val progressChannel by lazy {
            context.channel("jobs", NotificationManagerCompat.IMPORTANCE_LOW, R.string.job_channel)
        }

        /** What stopped without the user asking. */
        private val alertChannel by lazy {
            context.channel("job_alerts", NotificationManagerCompat.IMPORTANCE_DEFAULT, R.string.job_channel_alerts)
        }

        /** The service's notification: the job that needs an answer, else the running one, else the next. */
        fun ongoing(jobs: List<JobState>): Notification {
            val active = jobs.filter { it.keepsAppAlive }
            val job = active.minByOrNull { SHOWN_FIRST.indexOf(it.status) }
            val builder =
                builder(progressChannel)
                    .setOngoing(true)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                    .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                    .setContentTitle(context.getString(job?.kind.title()))
            if (job == null) return builder.build()
            val more = active.size - 1
            if (more > 0) builder.setSubText(context.resources.getQuantityString(R.plurals.job_more, more, more))
            if (job.status == JobStatus.WaitingForConflict) {
                builder
                    .setContentText(context.getString(R.string.job_waiting))
                    .addAction(
                        0,
                        context.getString(R.string.job_answer),
                        openApp(AnswerRequest.intent(context, job.id)),
                    )
            } else {
                val progress = job.progress
                val done = progress.percent
                builder.setContentText(progress.text(context)).setProgress(PERCENT, done ?: 0, done == null)
                builder.addAction(0, context.getString(R.string.job_pause), action(JobAction.Pause, job.id))
            }
            return builder
                .addAction(0, context.getString(R.string.job_cancel), action(JobAction.Cancel, job.id))
                .build()
        }

        /** Redraws the service's notification. */
        fun update(jobs: List<JobState>) = manager.notify(ONGOING_ID, ongoing(jobs))

        /** The user pauses this job from the notification, so [follow] offers Resume there too. */
        @Synchronized
        fun pausing(id: JobId) {
            pausedHere.putIfAbsent(id, false)
        }

        /** Shows "Paused" for a job of [pausing] once it stopped, and removes it when that is no longer true. */
        @Synchronized
        fun follow(jobs: List<JobState>) {
            // Before the saved jobs are loaded the list is empty too.
            if (jobs.isEmpty() || pausedHere.isEmpty()) return
            pausedHere.entries.removeAll { entry ->
                val (id, shown) = entry
                val job = jobs.firstOrNull { it.id == id }
                val status = job?.status
                val stopping = !shown && status?.isFinished == false
                if (status == JobStatus.Paused) {
                    if (!shown) showPaused(job)
                    entry.setValue(true)
                } else if (shown) {
                    manager.cancel(id.value.toString(), PAUSED_ID)
                }
                status != JobStatus.Paused && !stopping
            }
        }

        private fun showPaused(job: JobState) {
            val counted = job.progress.itemsTotal != null
            val text =
                if (counted) {
                    context.getString(R.string.job_paused_at, job.progress.text(context))
                } else {
                    context.getString(R.string.job_paused_start)
                }
            manager.notify(
                job.id.value.toString(),
                PAUSED_ID,
                builder(progressChannel)
                    .setContentTitle(context.getString(job.kind.title()))
                    .setContentText(text)
                    .addAction(0, context.getString(R.string.job_resume), action(JobAction.Resume, job.id))
                    .addAction(0, context.getString(R.string.job_cancel), action(JobAction.Cancel, job.id))
                    .build(),
            )
        }

        fun show(notice: JobNotice) {
            val text = context.getString(notice.text)
            manager.notify(
                notice.name,
                NOTICE_ID,
                builder(alertChannel)
                    .setContentTitle(context.getString(R.string.job_paused))
                    .setContentText(text)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                    .build(),
            )
        }

        fun clear(vararg notices: JobNotice) = notices.forEach { manager.cancel(it.name, NOTICE_ID) }

        private fun builder(channel: String): NotificationCompat.Builder =
            NotificationCompat
                .Builder(context, channel)
                .setSmallIcon(R.drawable.ic_stat_jobs)
                .setContentIntent(openApp())
                .setAutoCancel(true)

        private fun openApp(intent: Intent = Intent(context, MainActivity::class.java)): PendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                intent.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        /** The job's id is in the data, so each job and action keeps its own pending intent. */
        private fun action(
            action: JobAction,
            id: JobId,
        ): PendingIntent =
            PendingIntent.getBroadcast(
                context,
                0,
                Intent(context, JobActionReceiver::class.java)
                    .setAction(action.name)
                    .setData("job:${id.value}".toUri()),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )

        companion object {
            const val ONGOING_ID = 1
            private const val PAUSED_ID = 2
            private const val NOTICE_ID = 3
            private const val PERCENT = 100
            private val SHOWN_FIRST = listOf(JobStatus.WaitingForConflict, JobStatus.Running, JobStatus.Queued)

            @StringRes
            private fun JobKind?.title(): Int =
                when (this) {
                    JobKind.Copy -> R.string.job_copy

                    JobKind.Move -> R.string.job_move

                    JobKind.Trash -> R.string.job_trash

                    JobKind.Delete, JobKind.DeleteFromTrash -> R.string.job_delete

                    JobKind.Restore -> R.string.job_restore

                    JobKind.Extract -> R.string.job_extract

                    JobKind.Compress -> R.string.job_compress

                    JobKind.Receive -> R.string.job_receive

                    JobKind.Undo -> R.string.job_undo

                    JobKind.Rename,
                    JobKind.CreateFolder,
                    JobKind.CreateFile,
                    JobKind.UndoNewFolder,
                    JobKind.UndoNewFile,
                    null,
                    -> R.string.job_channel
                }
        }
    }

private fun JobProgress.text(context: Context): String {
    val bytes = bytesTotal
    val items = itemsTotal
    return when {
        bytes != null && bytes > 0 -> {
            context.getString(
                R.string.job_progress,
                Formatter.formatShortFileSize(context, bytesDone),
                Formatter.formatShortFileSize(context, bytes),
            )
        }

        items != null -> {
            context.resources.getQuantityString(R.plurals.job_progress_items, items.toInt(), itemsDone, items)
        }

        else -> {
            context.getString(R.string.job_counting)
        }
    }
}

private fun Context.channel(
    id: String,
    importance: Int,
    @StringRes name: Int,
): String {
    val channel = NotificationChannelCompat.Builder(id, importance).setName(getString(name)).build()
    NotificationManagerCompat.from(this).createNotificationChannel(channel)
    return id
}
