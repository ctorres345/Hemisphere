package io.github.ctorres345.hemisphere.jobs

import android.Manifest
import android.app.Activity
import android.app.Application
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** When the app asks for `POST_NOTIFICATIONS`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NotificationPermissionTest {
    private val permission = Manifest.permission.POST_NOTIFICATIONS
    private val queue = FakeJobQueue()
    private val prompt = NotificationPermission(queue)
    private val activity = Robolectric.buildActivity(Activity::class.java).get()
    private val asked = mutableListOf<String>()
    private val launcher =
        object : ActivityResultLauncher<String>() {
            override val contract: ActivityResultContract<String, *> = ActivityResultContracts.RequestPermission()

            override fun launch(
                input: String,
                options: ActivityOptionsCompat?,
            ) {
                asked += input
            }

            override fun unregister() = Unit
        }

    /** Each time the Activity comes to the front. */
    private fun comeToFront() =
        CoroutineScope(Dispatchers.Unconfined).launch { prompt.askOnFirstJob(activity, launcher) }

    @Test
    fun `asks once, on the first long job`() {
        comeToFront()
        queue.add(JobKind.Rename)
        assertEquals(emptyList<String>(), asked)
        queue.add()
        assertEquals(listOf(permission), asked)
        comeToFront()
        assertEquals("not again", listOf(permission), asked)
    }

    @Test
    fun `does not ask when it is granted`() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(permission)
        queue.add()
        comeToFront()
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    fun `stays quiet after a denial`() {
        shadowOf(activity.packageManager).setShouldShowRequestPermissionRationale(permission, true)
        queue.add()
        comeToFront()
        assertEquals(emptyList<String>(), asked)
    }

    @Test
    @Config(sdk = [32])
    fun `Android 12 has no such permission`() {
        queue.add()
        comeToFront()
        assertEquals(emptyList<String>(), asked)
    }
}
