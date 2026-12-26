package io.github.ctorres345.hemisphere.feature.browser.open

import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import io.github.ctorres345.hemisphere.feature.browser.BrowserExits
import io.github.ctorres345.hemisphere.feature.browser.BrowserRoute
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** The screen starts another app for a tapped file, or says that none can open it. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-420dpi")
class OpenInOtherAppTest : BrowserViewModelFixture() {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val uri: Uri = "content://files/internal/photo.jpg".toUri()
    private var answer = CompletableDeferred<FsResult<Uri>>(FsResult.Ok(uri))
    private val asked = mutableListOf<FsPath>()

    private val shareUris =
        object : ShareUriProvider {
            override suspend fun shareableUri(path: FsPath): FsResult<Uri> {
                asked += path
                return answer.await()
            }
        }

    @Before
    fun setUp() {
        shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("jpg", "image/jpeg")
        shadowOf(compose.activity.application).checkActivities(true)
        provider.addFolder(home, file("photo.jpg"))
    }

    private fun installViewer(type: String = "image/*") {
        val viewer = ComponentName("viewer", "viewer.Main")
        val packages = shadowOf(compose.activity.packageManager)
        packages.addActivityIfNotPresent(viewer)
        packages.addIntentFilterForActivity(
            viewer,
            IntentFilter(Intent.ACTION_VIEW).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("content")
                addDataType(type)
            },
        )
        // The chooser is part of Android; Robolectric has none until it is added.
        val chooser = ComponentName("android", "android.Chooser")
        packages.addActivityIfNotPresent(chooser)
        packages.addIntentFilterForActivity(
            chooser,
            IntentFilter(Intent.ACTION_CHOOSER).apply { addCategory(Intent.CATEGORY_DEFAULT) },
        )
    }

    private fun show(mode: InputMode = InputMode.Touch) {
        val viewModel = viewModel()
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides mode) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (mode.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme {
                    BrowserRoute(
                        viewModel,
                        shareUris,
                        exits = BrowserExits(),
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private val row get() = compose.onNodeWithText("photo.jpg", useUnmergedTree = false)

    private fun tap() {
        row.performClick()
        compose.waitForIdle()
    }

    private fun openMenu(name: String) {
        // Works in touch mode too, where the row takes no focus and so no key.
        compose.onNodeWithText(name).performMouseInput { rightClick() }
        compose.waitForIdle()
    }

    private fun started(): Intent? = shadowOf(compose.activity).nextStartedActivity

    /** Android's own list of apps, which it shows also when the user has a default for the type. */
    private fun assertOffersApps(type: String) {
        val chooser = started()!!
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        assertViews(IntentCompat.getParcelableExtra(chooser, Intent.EXTRA_INTENT, Intent::class.java)!!, type)
    }

    /** Android starts the default app for the type, or asks when there is none. */
    private fun assertOpens(type: String = "image/jpeg") = assertViews(started()!!, type)

    private fun assertViews(
        view: Intent,
        type: String,
    ) {
        assertEquals(Intent.ACTION_VIEW, view.action)
        assertEquals(uri, view.data)
        assertEquals(type, view.type)
        // Read and nothing else: no write, no persistable grant.
        assertEquals(Intent.FLAG_GRANT_READ_URI_PERMISSION, view.flags)
        assertNull("opened twice", started())
    }

    @Test
    fun `a tap leaves the choice of app to Android, for reading only`() {
        installViewer()
        show()

        tap()

        assertEquals(listOf(home.child("photo.jpg")), asked)
        assertOpens()
    }

    @Test
    fun `the A button, which Android sends as D-pad center, does the same`() {
        installViewer()
        show(InputMode.Gamepad)

        row.requestFocus()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()

        assertOpens()
    }

    @Test
    fun `a tap on a file of unknown type offers the apps, whatever the default`() {
        provider.addFolder(home, file("game.gba"))
        installViewer("*/*")
        show()

        compose.onNodeWithText("game.gba").performClick()
        compose.waitForIdle()

        assertOffersApps("*/*")
    }

    @Test
    fun `Open with in a file's menu offers the apps, for reading only`() {
        installViewer()
        show()

        openMenu("photo.jpg")
        compose.onNodeWithText("Open as").assertDoesNotExist()
        compose.onNodeWithText("Open with").performClick()
        compose.waitForIdle()

        assertOffersApps("image/jpeg")
    }

    @Test
    fun `Open as asks for the type with a gamepad, then offers the apps for it`() {
        provider.addFolder(home, file("README"))
        installViewer()
        show(InputMode.Gamepad)

        openMenu("README")
        compose.onNodeWithText("Open as").requestFocus()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        compose.onNodeWithText("Open with").assertDoesNotExist()
        assertNull(started())
        compose.onNodeWithText("Image").requestFocus()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()

        compose.onNodeWithText("Image").assertDoesNotExist()
        assertOffersApps("image/*")
    }

    @Test
    fun `with no app for the type picked in Open as the screen says so`() {
        provider.addFolder(home, file("README"))
        show()

        openMenu("README")
        compose.onNodeWithText("Open as").performClick()
        compose.onNodeWithText("Video").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("No app can open this file").assertIsDisplayed()
        assertNull(started())
    }

    @Test
    fun `a double tap opens the file once, and a later tap opens it again`() {
        installViewer()
        show()

        tap()
        tap()
        assertOpens()

        ShadowSystemClock.advanceBy(Duration.ofSeconds(2))
        tap()
        assertOpens()
    }

    @Test
    fun `with no app for the file the screen says so`() {
        show()

        tap()

        compose.onNodeWithText("No app can open this file").assertIsDisplayed()
        assertNull(started())
    }

    @Test
    fun `an app's file goes to Android's installer, for reading only`() {
        installViewer(APK_TYPE)
        shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("apk", APK_TYPE)
        provider.addFolder(home, file("game.apk"))
        show()

        compose.onNodeWithText("game.apk").performClick()
        compose.waitForIdle()

        assertEquals(listOf(home.child("game.apk")), asked)
        assertOpens(APK_TYPE)
    }

    /** Shows a folder with an app file while a copy runs, and taps the file. */
    private fun tapAppWhileCopying(installsAllowed: Boolean = false) {
        installViewer(APK_TYPE)
        shadowOf(MimeTypeMap.getSingleton()).addExtensionMimeTypeMapping("apk", APK_TYPE)
        shadowOf(compose.activity.packageManager).setCanRequestPackageInstalls(installsAllowed)
        provider.addFolder(home, file("game.apk"))
        runBlocking { jobs.enqueue(JobRequest(JobKind.Copy, listOf(home.child("big.bin")), music)) }
        show(InputMode.Gamepad)
        compose.onNodeWithText("game.apk").performClick()
        compose.waitForIdle()
    }

    @Test
    @Config(sdk = [30])
    fun `on Android 11 an app file warns that running jobs may pause, and Continue opens it`() {
        tapAppWhileCopying()
        compose.onNodeWithText("Cancel").assertIsFocused()
        assertNull(started())

        compose.onNodeWithText("Continue").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Continue").assertDoesNotExist()
        assertOpens(APK_TYPE)
    }

    @Test
    @Config(sdk = [30])
    fun `Cancel in the warning opens nothing, and the next tap asks again`() {
        tapAppWhileCopying()

        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Continue").assertDoesNotExist()
        assertNull(started())

        compose.onNodeWithText("game.apk").performClick()
        compose.onNodeWithText("Continue").assertIsDisplayed()
    }

    @Test
    @Config(sdk = [30])
    fun `with installs already allowed there is no warning`() {
        tapAppWhileCopying(installsAllowed = true)

        assertOpens(APK_TYPE)
    }

    @Test
    fun `on newer Android versions there is no warning`() {
        tapAppWhileCopying()

        assertOpens(APK_TYPE)
    }

    @Test
    fun `a file that is gone says so and starts nothing`() {
        installViewer()
        answer = CompletableDeferred(FsResult.Err(FsError.NotFound))
        show()

        tap()

        compose.onNodeWithText("This file no longer exists.").assertIsDisplayed()
        assertNull(started())
    }

    @Test
    fun `a file found after the user left the app opens when they come back`() {
        installViewer()
        answer = CompletableDeferred()
        show()
        tap()

        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        answer.complete(FsResult.Ok(uri))
        compose.waitForIdle()
        assertNull(started())

        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertOpens()
    }

    private companion object {
        const val APK_TYPE = "application/vnd.android.package-archive"
    }
}
