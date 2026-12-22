package io.github.ctorres345.hemisphere.jobs

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.keepsAppAlive
import io.github.ctorres345.hemisphere.core.jobs.pauseLongJobs
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration.Companion.seconds

/** Asks Android to start [JobService]. A seam for tests: Robolectric never refuses a start. */
fun interface JobServiceStarter {
    /** Throws [IllegalStateException] when Android 12+ refuses a start from the background. */
    fun start()
}

/** Starts [JobService] in the foreground. */
class ForegroundJobServiceStarter
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : JobServiceStarter {
        override fun start() = ContextCompat.startForegroundService(context, Intent(context, JobService::class.java))
    }

/**
 * Decides when [JobService] runs (ADR 0005: the queue does not know about it): while any long job
 * is queued or running. When Android does not let it run, the long jobs are paused instead, so no copy runs
 * in a process that can be killed at any moment. They stay paused until the user resumes them.
 */
@Singleton
class JobServiceHost
    @Inject
    constructor(
        private val queue: Lazy<JobQueue>,
        private val starter: JobServiceStarter,
        private val notifications: JobNotifications,
        @IoDispatcher dispatcher: CoroutineDispatcher,
    ) {
        private data class Service(
            val runs: Boolean = false,
            val attempts: Int = 0,
            val pausing: Boolean = false,
        )

        private val scope = CoroutineScope(SupervisorJob() + dispatcher)
        private val service = MutableStateFlow(Service())

        /** Watches the queue until the process ends. Called once, from `Application.onCreate`. */
        fun start() {
            scope.launch {
                val jobs = queue.get().observe()
                launch { jobs.collect(notifications::follow) }
                // The value counts the stopped and refused services so far, so a new job starts it again
                // after each of them, and one start is never asked for twice. The jobs are read
                // at that moment: a list from before a pause would ask for a refused start again.
                combine(jobs, service) { _, service ->
                    // A job waiting for an answer keeps the service but never starts it: after the process
                    // died it has no runner.
                    val needed = jobs.value.any { it.keepsAppAlive && it.status != JobStatus.WaitingForConflict }
                    service.attempts.takeIf { needed && !service.runs && !service.pausing }
                }.distinctUntilChanged().filterNotNull().collect { startService() }
            }
        }

        fun onServiceStarted() = service.update { it.copy(runs = true) }

        fun onServiceStopped() = service.update { it.copy(runs = false, attempts = it.attempts + 1) }

        /**
         * Android refused the service or ended its time: shows [notice] at once, then pauses the long
         * jobs in the app's own scope, since the service must stop without waiting for them.
         */
        fun pauseAll(notice: JobNotice) {
            service.update { it.copy(pausing = true, attempts = it.attempts + 1) }
            notifications.show(notice)
            scope.launch {
                try {
                    val queue = queue.get()
                    // Each job until it stopped once: the user may resume one while another still stops.
                    val stopping = queue.pauseLongJobs().toMutableSet()
                    withTimeoutOrNull(STOP_LIMIT) {
                        queue.observe().first { jobs ->
                            stopping.retainAll(jobs.filter { it.keepsAppAlive }.map { it.id }.toSet())
                            stopping.isEmpty()
                        }
                    }
                } catch (e: SQLiteException) {
                    Log.w(TAG, "Could not save the paused jobs", e)
                    delay(RETRY)
                } finally {
                    service.update { it.copy(pausing = false) }
                }
            }
        }

        private fun startService() {
            try {
                starter.start()
            } catch (e: IllegalStateException) {
                Log.w(TAG, "The app is not in front, so Android refused the job service. Long jobs are paused.", e)
                pauseAll(JobNotice.NotAllowed)
            }
        }

        private companion object {
            const val TAG = "HemisphereJobs"
            val RETRY = 5.seconds
            val STOP_LIMIT = 30.seconds
        }
    }
