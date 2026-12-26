package io.github.ctorres345.hemisphere.ftp

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.content.getSystemService
import androidx.test.core.app.ApplicationProvider
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.testing.FakeFtpServer
import io.github.ctorres345.hemisphere.jobs.IdleApplication
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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

/** [FtpServiceHost] and [FtpService] together, over a server that opens no port. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = IdleApplication::class)
class FtpServiceTest {
    private val app = ApplicationProvider.getApplicationContext<IdleApplication>()
    private val server = FakeFtpServer()
    private val notifications = FtpNotifications(app)
    private var starts = 0
    private var refuse = false
    private val host =
        FtpServiceHost(
            server = { server },
            starter = {
                starts++
                check(!refuse) { "not allowed from the background" }
            },
            notifications = notifications,
            dispatcher = Dispatchers.Unconfined,
        )
    private val on = FtpServerState.On("192.168.1.20", 2121)

    /** The real graph that Hilt injects first asks for the shared storage, which Robolectric has none of. */
    @Before
    fun addSharedStorage() {
        ShadowEnvironment.addExternalDir(app.filesDir.path)
    }

    private fun service(): ServiceController<FtpService> =
        Robolectric.buildService(FtpService::class.java).create().also {
            it.get().server = server
            it.get().host = host
            it.get().notifications = notifications
        }

    private fun ServiceController<FtpService>.run() = apply { startCommand(0, 1) }

    private val ServiceController<FtpService>.stopped get() = shadowOf(get()).isStoppedBySelf

    private fun posted(id: Int): Notification? =
        checkNotNull(app.getSystemService<NotificationManager>())
            .activeNotifications
            .firstOrNull { it.id == id }
            ?.notification

    private val Notification.text get() = extras.getString(Notification.EXTRA_TEXT)

    @Test
    fun `the service runs only once the user starts the server`() {
        host.start()
        assertEquals(0, starts)
        server.start()
        assertEquals(1, starts)
        service().run()
        server.state.value = on
        assertEquals("the service already runs", 1, starts)
    }

    @Test
    fun `it runs in the foreground without a time limit, and Android does not start it again`() {
        server.start()
        val controller = service()
        assertEquals(Service.START_NOT_STICKY, controller.get().onStartCommand(null, 0, 1))
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE, controller.get().foregroundServiceType)
        assertNotNull(shadowOf(controller.get()).lastForegroundNotification)
    }

    @Test
    fun `the notification shows the address and who is connected, and its button stops the server`() {
        host.start()
        server.start()
        val controller = service().run()
        server.state.value = on.copy(clients = listOf("192.168.1.5"))

        val shown = checkNotNull(posted(FtpNotifications.ONGOING_ID))
        assertEquals("ftp://192.168.1.20:2121", shown.text)
        assertEquals("1 connected", shown.extras.getString(Notification.EXTRA_SUB_TEXT))
        assertEquals(listOf("Stop"), shown.actions.map { it.title.toString() })
        shown.actions
            .single()
            .actionIntent
            .send()
        val pressed = shadowOf(app).nextStartedService
        assertEquals(FtpService.STOP, pressed.action)

        controller.get().onStartCommand(pressed, 0, 2)
        assertEquals(FtpServerState.Off(FtpOffReason.Stopped), server.state.value)
        assertTrue(controller.stopped)
        controller.destroy()
        assertEquals(1, starts)
        assertNull("the user stopped it, so it is no news", posted(FtpNotifications.STOPPED_ID))
    }

    @Test
    fun `it says why the server stopped by itself, until the next start`() {
        host.start()
        listOf(
            FtpOffReason.NetworkGone to "The network changed or was lost. Start sharing again in Hemisphere.",
            FtpOffReason.Idle to "Nobody was connected for 15 minutes.",
        ).forEach { (reason, text) ->
            server.start()
            assertNull(posted(FtpNotifications.STOPPED_ID))
            server.state.value = on
            server.stop(reason)
            assertEquals(text, posted(FtpNotifications.STOPPED_ID)?.text)
        }
    }

    @Test
    fun `a start that failed is not told in a notification`() {
        host.start()
        server.start()
        server.stop(FtpOffReason.NoNetwork)
        assertNull(posted(FtpNotifications.STOPPED_ID))
    }

    @Test
    fun `the server stops when Android ends the service`() {
        host.start()
        server.start()
        val controller = service().run()
        server.state.value = on
        server.closesSlowly = true
        controller.destroy()
        assertEquals("the server that is ending gets no new service", 1, starts)
        server.state.value = FtpServerState.Off(FtpOffReason.System)
        assertEquals(
            "Android stopped it. Start sharing again in Hemisphere.",
            posted(FtpNotifications.STOPPED_ID)?.text,
        )
        assertEquals(1, starts)
        server.start()
        assertEquals("the next start gets one", 2, starts)
    }

    @Test
    fun `it asks the server to stop when Android ends the service`() {
        server.start()
        service().run().destroy()
        assertEquals(FtpServerState.Off(FtpOffReason.System), server.state.value)
    }

    @Test
    fun `a command that comes when the server is off already ends the service`() {
        listOf(FtpService.STOP, null).forEach { action ->
            server.start()
            val controller = service().run()
            server.stop()
            // Android takes no notice of that end when the next command, with a new id, already waits.
            controller.get().onStartCommand(Intent(action), 0, 2)
            assertEquals("$action", 2, shadowOf(controller.get()).stopSelfId)
            controller.destroy()
        }
    }

    @Test
    fun `the server stops when Android refuses the service`() {
        host.start()
        refuse = true
        server.start()
        assertEquals(FtpServerState.Off(FtpOffReason.System), server.state.value)
    }

    @Test
    fun `a server started again while the old service ends gets a new one`() {
        host.start()
        server.start()
        val controller = service().run()
        server.stop()
        server.start()
        controller.destroy()
        assertEquals(FtpServerState.Starting, server.state.value)
        assertEquals(2, starts)
    }

    @Test
    fun `it keeps the CPU awake only while the server is on`() {
        server.start()
        val controller = service().run()
        val lock = checkNotNull(ShadowPowerManager.getLatestWakeLock())
        assertTrue(lock.isHeld)
        server.stop()
        assertFalse(lock.isHeld)
        controller.destroy()
    }

    @Test
    fun `a Stop button left on screen starts nothing`() {
        val controller = service()
        controller.get().onStartCommand(Intent(FtpService.STOP), 0, 1)
        assertTrue(controller.stopped)
        assertEquals(FtpServerState.Off(), server.state.value)
    }

    @Test
    fun `it really asks Android for the FTP service`() {
        ForegroundFtpServiceStarter(app).start()
        assertEquals(FtpService::class.java.name, shadowOf(app).nextStartedService.component?.className)
    }
}
