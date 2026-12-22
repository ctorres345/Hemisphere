package io.github.ctorres345.hemisphere.jobs

import android.annotation.SuppressLint
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.getSystemService
import dagger.hilt.android.AndroidEntryPoint
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.keepsAppAlive
import io.github.ctorres345.hemisphere.core.model.JobState
import io.github.ctorres345.hemisphere.core.model.JobStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.seconds

/**
 * Keeps the app alive while long jobs run, and shows them in one notification (architecture §4). It
 * holds no job logic: [JobServiceHost] starts it, the queue runs the jobs, and it stops itself when no
 * long job is left. It is never restarted by the system, since jobs come back `Paused` after the
 * process dies.
 */
@AndroidEntryPoint
class JobService : Service() {
    @Inject lateinit var queue: JobQueue

    @Inject lateinit var host: JobServiceHost

    @Inject lateinit var notifications: JobNotifications

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var watching: Job? = null
    private var lastStartId = 0

    /** A foreground service does not keep the CPU awake by itself once the screen is off. */
    private val wakeLock by lazy {
        checkNotNull(getSystemService<PowerManager>())
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Hemisphere:jobs")
            .apply { setReferenceCounted(false) }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int,
    ): Int {
        lastStartId = startId
        if (!enterForeground()) return START_NOT_STICKY
        host.onServiceStarted()
        notifications.clear(JobNotice.TimeLimit, JobNotice.NotAllowed)
        if (watching?.isActive != true) watching = scope.launch { watch() }
        return START_NOT_STICKY
    }

    /** False when Android refuses: on 15+ it does once the app used up its 6 hours. */
    @SuppressLint("InlinedApi") // ServiceCompat leaves the type out before Android 10.
    private fun enterForeground(): Boolean =
        try {
            ServiceCompat.startForeground(
                this,
                JobNotifications.ONGOING_ID,
                notifications.ongoing(queue.observe().value),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
            true
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Android refused to run the job service", e)
            host.pauseAll(JobNotice.NotAllowed)
            stopSelf()
            false
        }

    /** Always draws the newest jobs: an older list could show a job that stopped meanwhile as running. */
    private suspend fun watch() {
        val jobs = queue.observe()
        while (jobs.value.any { it.keepsAppAlive }) {
            val drawn = jobs.value
            holdCpu(drawn)
            notifications.update(drawn)
            delay(UPDATE_EVERY)
            jobs.first { it !== drawn }
        }
        // With the id, so a start that arrived meanwhile keeps the service.
        stopSelf(lastStartId)
    }

    /** A job that only waits for an answer needs no CPU. */
    private fun holdCpu(jobs: List<JobState>) {
        val working = jobs.any { it.keepsAppAlive && it.status != JobStatus.WaitingForConflict }
        if (working) wakeLock.acquire(WAKE_LOCK_LIMIT.inWholeMilliseconds) else releaseCpu()
    }

    private fun releaseCpu() {
        if (wakeLock.isHeld) wakeLock.release()
    }

    /** Android 15+: the `dataSync` time is used up. A service that does not stop within seconds crashes the app. */
    override fun onTimeout(
        startId: Int,
        fgsType: Int,
    ) {
        // No more updates: one after the stop would leave the notification behind.
        watching?.cancel()
        host.pauseAll(JobNotice.TimeLimit)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        releaseCpu()
        host.onServiceStopped()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "HemisphereJobs"
        val UPDATE_EVERY = 1.seconds

        /** A backstop only: the lock is released when the service ends, and taken again with each update. */
        val WAKE_LOCK_LIMIT = 6.hours
    }
}
