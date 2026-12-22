package io.github.ctorres345.hemisphere.jobs

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.util.Log
import dagger.Lazy
import dagger.hilt.android.AndroidEntryPoint
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.JobId
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What a job notification's buttons do. */
enum class JobAction { Pause, Resume, Cancel }

/** Passes a notification button to the queue. Only the app's own pending intents reach it. */
@AndroidEntryPoint
class JobActionReceiver : BroadcastReceiver() {
    /** Lazy: a cold start opens the queue on [dispatcher], not on the main thread. */
    @Inject lateinit var queue: Lazy<JobQueue>

    @Inject lateinit var notifications: JobNotifications

    @Inject @IoDispatcher
    lateinit var dispatcher: CoroutineDispatcher

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val action = JobAction.entries.firstOrNull { it.name == intent.action }
        val id =
            intent.data
                ?.schemeSpecificPart
                ?.toLongOrNull()
                ?.let(::JobId)
        if (action == null || id == null) return
        val pending = goAsync()
        CoroutineScope(dispatcher).launch {
            try {
                run(action, id)
            } catch (e: SQLiteException) {
                Log.w("HemisphereJobs", "$action was not saved", e)
            } finally {
                pending?.finish()
            }
        }
    }

    internal suspend fun run(
        action: JobAction,
        id: JobId,
    ) {
        when (action) {
            JobAction.Pause -> {
                notifications.pausing(id)
                queue.get().pause(id)
            }

            // JobServiceHost sees the job run and starts the service, or pauses it again if it may not.
            JobAction.Resume -> {
                queue.get().resume(id)
            }

            JobAction.Cancel -> {
                queue.get().cancel(id)
            }
        }
    }
}
