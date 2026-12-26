package io.github.ctorres345.hemisphere.jobs

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.pm.ServiceInfo
import android.database.sqlite.SQLiteFullException
import android.os.Looper
import androidx.core.content.getSystemService
import androidx.test.core.app.ApplicationProvider
import dagger.Lazy
import io.github.ctorres345.hemisphere.HemisphereApplication
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.MountScan
import io.github.ctorres345.hemisphere.core.jobs.pauseLongJobs
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobProgress
import io.github.ctorres345.hemisphere.core.model.JobStatus
import io.github.ctorres345.hemisphere.core.testing.FakeFtpServer
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.ftp.FtpNotifications
import io.github.ctorres345.hemisphere.ftp.FtpServiceHost
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowEnvironment
import org.robolectric.shadows.ShadowPowerManager
import java.util.concurrent.TimeUnit
import kotlin.coroutines.CoroutineContext

/** The real Hilt graph, for the injected service, without the work the app starts in the background. */
class IdleApplication : HemisphereApplication() {
    var idle = true

    override fun startWatches() {
        if (!idle) super.startWatches()
    }
}

private val neverRuns =
    object : CoroutineDispatcher() {
        override fun dispatch(
            context: CoroutineContext,
            block: Runnable,
        ) = Unit
    }

/** [JobServiceHost] and [JobService] together, over a queue that runs nothing. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = IdleApplication::class)
class JobServiceTest {
    private val app = ApplicationProvider.getApplicationContext<IdleApplication>()
    private val queue = FakeJobQueue()
    private val notifications = JobNotifications(app)
    private var starts = 0
    private var refuse = false
    private val host =
        JobServiceHost(
            queue = { queue },
            starter = {
                starts++
                check(!refuse) { "not allowed from the background" }
            },
            notifications = notifications,
            dispatcher = Dispatchers.Unconfined,
        )

    /** The real graph that Hilt injects first asks for the shared storage, which Robolectric has none of. */
    @Before
    fun addSharedStorage() {
        ShadowEnvironment.addExternalDir(app.filesDir.path)
    }

    private fun service(): ServiceController<JobService> =
        Robolectric.buildService(JobService::class.java).create().also {
            // Hilt gave it the app's real queue in onCreate; nothing has used it yet.
            it.get().queue = queue
            it.get().host = host
            it.get().notifications = notifications
        }

    private fun ServiceController<JobService>.run() = apply { startCommand(0, 1) }

    private val ServiceController<JobService>.stopped get() = shadowOf(get()).isStoppedBySelf

    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(seconds, TimeUnit.SECONDS)

    private fun posted(tag: String): Notification? =
        checkNotNull(app.getSystemService<NotificationManager>())
            .activeNotifications
            .firstOrNull { it.tag == tag }
            ?.notification

    @Test
    fun `a long job starts the service once`() {
        host.start()
        assertEquals(0, starts)
        val first = queue.add(status = JobStatus.Queued)
        assertEquals(1, starts)
        service().run()
        queue.set(first, JobStatus.Running)
        queue.add()
        assertEquals("the service already runs", 1, starts)
    }

    @Test
    fun `the app starts the watch when it starts`() {
        app.idle = false
        app.jobServiceHost = Lazy { host }
        app.ftpServiceHost = Lazy { FtpServiceHost({ FakeFtpServer() }, { }, FtpNotifications(app), neverRuns) }
        app.mountScan = Lazy { MountScan({ error("no volumes") }, { emptySet() }, neverRuns) }
        app.onCreate()
        queue.add(status = JobStatus.Queued)
        assertEquals(1, starts)
    }

    @Test
    fun `Paused says what was paused and how far it got`() {
        host.start()
        val job = queue.add()
        notifications.pausing(job)
        queue.set(job, JobStatus.Paused, JobProgress(itemsTotal = 1, bytesDone = 15_000_000, bytesTotal = 700_000_000))
        val extras = checkNotNull(paused(job)).extras
        assertEquals("Copying files", extras.getString(Notification.EXTRA_TITLE))
        assertEquals("Paused, 15 MB of 700 MB", extras.getString(Notification.EXTRA_TEXT))
    }

    @Test
    fun `short jobs and paused jobs never start it`() {
        host.start()
        queue.add(JobKind.Rename)
        queue.add(JobKind.CreateFolder, JobStatus.Queued)
        assertEquals(0, starts)
        val copy = queue.add(status = JobStatus.Queued)
        queue.set(copy, JobStatus.Paused)
        service().run().destroy()
        assertEquals("only the queued copy did", 1, starts)
    }

    @Test
    fun `it runs in the foreground as dataSync and is not restarted by the system`() {
        queue.add()
        val controller = service()
        assertEquals(Service.START_NOT_STICKY, controller.get().onStartCommand(null, 0, 1))
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC, controller.get().foregroundServiceType)
        assertNotNull(shadowOf(controller.get()).lastForegroundNotification)
    }

    @Test
    fun `it stops when the last long job ends`() {
        val first = queue.add()
        val second = queue.add(status = JobStatus.Queued)
        val controller = service().run()
        queue.set(first, JobStatus.Done)
        pass(seconds = 2)
        assertFalse("one job still waits for its turn", controller.stopped)
        queue.set(second, JobStatus.WaitingForConflict)
        pass(seconds = 2)
        assertFalse("a job that waits for an answer keeps it", controller.stopped)
        queue.set(second, JobStatus.Paused)
        pass(seconds = 2)
        assertTrue(controller.stopped)
    }

    @Test
    fun `a job queued while it stops starts it again`() {
        host.start()
        val first = queue.add()
        val controller = service().run()
        queue.set(first, JobStatus.Done)
        pass(seconds = 2)
        queue.add()
        assertEquals(1, starts)
        controller.destroy()
        assertEquals(2, starts)
    }

    @Test
    fun `it keeps the CPU awake only while a job works`() {
        val job = queue.add()
        val controller = service().run()
        val lock = checkNotNull(ShadowPowerManager.getLatestWakeLock())
        assertTrue(lock.isHeld)
        queue.set(job, JobStatus.WaitingForConflict)
        pass(seconds = 2)
        assertFalse("waiting for an answer", lock.isHeld)
        queue.set(job, JobStatus.Running)
        pass(seconds = 2)
        assertTrue(lock.isHeld)
        controller.destroy()
        assertFalse("the service ended", lock.isHeld)
    }

    @Test
    fun `the notification follows the progress`() {
        val job = queue.add()
        service().run()
        queue.set(job, JobStatus.Running, JobProgress(bytesDone = 50, bytesTotal = 200))
        pass(seconds = 2)
        val shown =
            checkNotNull(app.getSystemService<NotificationManager>())
                .activeNotifications
                .first { it.id == JobNotifications.ONGOING_ID }
                .notification
        assertEquals(25, shown.extras.getInt(Notification.EXTRA_PROGRESS))
    }

    @Test
    fun `a timeout pauses every long job and stops at once`() {
        host.start()
        val running = queue.add()
        val waiting = queue.add(status = JobStatus.Queued)
        val answer = queue.add(status = JobStatus.WaitingForConflict)
        val short = queue.add(JobKind.Rename)
        val controller = service().run()
        controller.get().onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        assertTrue(controller.stopped)
        listOf(running, waiting, answer).forEach { assertEquals(JobStatus.Paused, queue.statusOf(it)) }
        assertEquals(JobStatus.Running, queue.statusOf(short))
        assertNotNull(posted(JobNotice.TimeLimit.name))
        controller.destroy()
        assertEquals("nothing starts it again", 1, starts)
    }

    @Test
    fun `a timeout pauses the jobs waiting for their turn first`() {
        val recorder = PauseRecorder(queue)
        val running = queue.add()
        val queued = queue.add(status = JobStatus.Queued)
        val recording = JobServiceHost({ recorder }, { }, notifications, Dispatchers.Unconfined)
        recording.pauseAll(JobNotice.TimeLimit)
        assertEquals(listOf(queued, running), recorder.paused)
    }

    @Test
    fun `a refused start keeps the jobs paused until the user resumes them`() {
        host.start()
        refuse = true
        val job = queue.add(status = JobStatus.Queued)
        assertEquals(JobStatus.Paused, queue.statusOf(job))
        assertNotNull(posted(JobNotice.NotAllowed.name))
        assertEquals(1, starts)

        runBlocking { queue.resume(job) }
        assertEquals("refused again", JobStatus.Paused, queue.statusOf(job))
        assertEquals(2, starts)

        refuse = false
        runBlocking { queue.resume(job) }
        assertEquals(JobStatus.Queued, queue.statusOf(job))
        service().run()
        assertNull("the notice goes away once it runs", posted(JobNotice.NotAllowed.name))
    }

    @Test
    fun `it really asks Android for the job service`() {
        ForegroundJobServiceStarter(app).start()
        assertEquals(JobService::class.java.name, shadowOf(app).nextStartedService.component?.className)
    }

    @Test
    fun `a job left waiting for an answer by an earlier run does not start it`() {
        val job = queue.add(status = JobStatus.WaitingForConflict)
        host.start()
        assertEquals(0, starts)
        queue.set(job, JobStatus.Running)
        assertEquals(1, starts)
    }

    @Test
    fun `a start that finds no job left does not stop it from watching the next one`() {
        val controller = service().run()
        val job = queue.add()
        controller.startCommand(0, 2)
        queue.set(job, JobStatus.Done)
        pass(seconds = 2)
        assertTrue(controller.stopped)
    }

    @Test
    fun `a job resumed while another still stops gets the service again`() {
        val slow = queue.add()
        val stuck =
            object : JobQueue by queue {
                override suspend fun pause(id: JobId) {
                    if (id != slow) queue.pause(id)
                }
            }
        val host = JobServiceHost({ stuck }, { starts++ }, notifications, Dispatchers.Unconfined)
        val quick = queue.add(status = JobStatus.Queued)
        host.start()
        starts = 0
        host.pauseAll(JobNotice.TimeLimit)
        runBlocking { queue.resume(quick) }
        assertEquals("one job still stops", 0, starts)
        queue.set(slow, JobStatus.Paused)
        assertEquals(1, starts)
    }

    @Test
    fun `Paused stays after the last progress and goes away when the job is resumed elsewhere`() {
        host.start()
        val job = queue.add()
        val controller = service().run()
        queue.set(job, JobStatus.Running, JobProgress(bytesDone = 1, bytesTotal = 9))
        press(JobAction.Pause, job)
        pass(seconds = 2)
        assertTrue(controller.stopped)
        controller.destroy()
        assertNotNull(paused(job))
        runBlocking { queue.resume(job) }
        assertNull(paused(job))
    }

    @Test
    fun `Paused waits until the job stopped, and goes away when it is cancelled`() {
        host.start()
        val job = queue.add()
        notifications.pausing(job)
        queue.set(job, JobStatus.Running, JobProgress(bytesDone = 1))
        assertNull("still stopping", paused(job))
        queue.set(job, JobStatus.Paused)
        assertNotNull(paused(job))
        runBlocking { queue.cancel(job) }
        assertNull(paused(job))
    }

    @Test
    fun `Paused from an earlier process is followed too`() {
        host.start()
        val job = queue.add()
        press(JobAction.Pause, job)
        val afterRestart = JobNotifications(app)
        afterRestart.follow(emptyList())
        assertNotNull("the jobs are not loaded yet", paused(job))
        queue.set(job, JobStatus.Queued)
        afterRestart.follow(queue.observe().value)
        assertNull(paused(job))
    }

    @Test
    fun `Pause on a job that just ended shows nothing`() {
        host.start()
        val job = queue.add(status = JobStatus.Done)
        press(JobAction.Pause, job)
        queue.add(JobKind.Rename)
        assertNull(paused(job))
    }

    @Test
    fun `a new job within a second of the last one keeps the service`() {
        val first = queue.add()
        val controller = service().run()
        queue.set(first, JobStatus.Done)
        queue.add()
        pass(seconds = 3)
        assertFalse(controller.stopped)
    }

    @Test
    fun `a pause that cannot be saved does not hold back the others`() {
        val running = queue.add()
        val queued = queue.add(status = JobStatus.Queued)
        val full =
            object : JobQueue by queue {
                override suspend fun pause(id: JobId) {
                    if (id == queued) throw SQLiteFullException() else queue.pause(id)
                }
            }
        assertThrows(SQLiteFullException::class.java) { runBlocking { full.pauseLongJobs() } }
        assertEquals(JobStatus.Paused, queue.statusOf(running))
    }

    private fun paused(job: JobId) = posted(job.value.toString())

    private fun press(
        action: JobAction,
        job: JobId,
    ) = runBlocking { receiver().run(action, job) }

    private fun receiver() =
        JobActionReceiver().also {
            it.queue = Lazy { queue }
            it.notifications = notifications
        }

    @Test
    fun `notification buttons reach the queue`() {
        host.start()
        val job = queue.add()

        press(JobAction.Pause, job)
        assertEquals(JobStatus.Paused, queue.statusOf(job))
        assertEquals(listOf("Resume", "Cancel"), paused(job)?.actions?.map { it.title.toString() })

        press(JobAction.Resume, job)
        assertEquals(JobStatus.Queued, queue.statusOf(job))
        assertNull(paused(job))

        press(JobAction.Cancel, job)
        assertEquals(JobStatus.Cancelled, queue.statusOf(job))
    }
}
