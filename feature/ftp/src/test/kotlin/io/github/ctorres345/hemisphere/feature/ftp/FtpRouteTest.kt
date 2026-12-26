package io.github.ctorres345.hemisphere.feature.ftp

import android.Manifest.permission.ACCESS_LOCAL_NETWORK
import android.Manifest.permission.POST_NOTIFICATIONS
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** What Android is asked before the server starts. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FtpRouteTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val fakes = FtpFakes()
    private val asked = mutableListOf<List<String>>()

    /** Android's question, answered with a no when the test says so. */
    private val registry =
        object : ActivityResultRegistry() {
            var requestCode = 0

            override fun <I, O> onLaunch(
                requestCode: Int,
                contract: ActivityResultContract<I, O>,
                input: I,
                options: ActivityOptionsCompat?,
            ) {
                this.requestCode = requestCode
                asked += (input as Array<*>).map { it.toString() }
            }
        }

    private fun sayNo() {
        compose.runOnUiThread { registry.dispatchResult(registry.requestCode, mapOf(POST_NOTIFICATIONS to false)) }
        compose.waitForIdle()
    }

    private fun pressStart() {
        fakes.settings.settings.value = FtpSettings(folder = FsPath.root(FakeVolumeRepository.TEST_VOLUME))
        val viewModel = fakes.viewModel(Dispatchers.Main)
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry = registry
            }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                HemisphereTheme { FtpRoute(viewModel, onBack = {}) }
            }
        }
        compose.onNodeWithText("Start sharing").performClick()
        compose.waitForIdle()
    }

    private val state get() = fakes.server.state.value

    @Test
    fun `it asks for the notification first, and a no starts the server too`() {
        pressStart()
        assertEquals(listOf(listOf(POST_NOTIFICATIONS)), asked)
        assertEquals(FtpServerState.Off(), state)

        sayNo()
        assertNotEquals(FtpServerState.Off(), state)
    }

    @Test
    fun `it does not ask again after a no`() {
        shadowOf(compose.activity.packageManager).setShouldShowRequestPermissionRationale(POST_NOTIFICATIONS, true)
        pressStart()
        assertEquals(emptyList<List<String>>(), asked)
        assertNotEquals(FtpServerState.Off(), state)
    }

    @Test
    fun `only Android 17 and newer ask to reach devices nearby`() {
        assertEquals(emptyList<String>(), startPermissions(sdk = 32))
        assertEquals(listOf(POST_NOTIFICATIONS), startPermissions(sdk = 36))
        assertEquals(listOf(ACCESS_LOCAL_NETWORK, POST_NOTIFICATIONS), startPermissions(sdk = 37))
    }
}
