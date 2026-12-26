package io.github.ctorres345.hemisphere.feature.ftp

import android.content.ClipDescription
import android.content.ClipboardManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.core.content.getSystemService
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.domain.ftp.SharedFolderName
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.ProviderRef
import io.github.ctorres345.hemisphere.feature.ftp.FtpSamples.with
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What the screen says and sends in each state, and the D-pad. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class FtpScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var state by mutableStateOf(FtpSamples.off)
    private val sent = mutableListOf<FtpIntent>()
    private var starts = 0
    private var settingsOpened = 0

    private fun show(
        first: FtpUiState,
        input: InputMode = InputMode.Touch,
    ) {
        state = first
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides input) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { if (input.showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme {
                    FtpScreen(
                        state = state,
                        onIntent = { sent += it },
                        exits = FtpExits(onStart = { starts++ }, onOpenAppSettings = { settingsOpened++ }),
                    )
                }
            }
        }
        compose.waitForIdle()
    }

    private fun change(new: FtpUiState) {
        state = new
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun isSecure() = compose.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Test
    fun `before the first start it warns that FTP is not encrypted`() {
        show(FtpSamples.off)

        compose.onNodeWithText("Sharing is off").assertIsDisplayed()
        compose.onNodeWithText("which is not encrypted", substring = true).assertIsDisplayed()
        compose.onNodeWithText("only on a Wi-Fi you trust", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Start sharing").performClick()
        assertEquals(1, starts)
    }

    @Test
    fun `it follows the server from start to stop`() {
        show(FtpSamples.off)
        change(FtpSamples.off.with { copy(server = FtpServerState.Starting) })
        compose.onNodeWithText("Starting…").assertIsDisplayed()

        change(FtpSamples.sharing)
        compose.onNodeWithText("Sharing is on").assertIsDisplayed()
        compose.onNodeWithText("ftp://192.168.1.20:2121").assertIsDisplayed()
        compose.onNodeWithText("hemisphere").assertIsDisplayed()
        compose.onNodeWithText("192.168.1.30").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Stop sharing").performScrollTo().performClick()
        assertEquals(listOf<FtpIntent>(FtpIntent.Stop), sent)

        // As from the notification.
        change(FtpSamples.off.with { copy(server = FtpServerState.Off(FtpOffReason.Stopped)) })
        compose.onNodeWithText("Start sharing").assertIsEnabled()
        compose.onNodeWithText("ftp://192.168.1.20:2121").assertDoesNotExist()
    }

    @Test
    fun `without Wi-Fi Start is off and it says why`() {
        show(FtpSamples.off.with { copy(hasNetwork = false) })

        compose.onNodeWithText("Start sharing").assertIsNotEnabled()
        compose.onNodeWithText("Connect to Wi-Fi to share", substring = true).assertIsDisplayed()
    }

    @Test
    fun `when the Wi-Fi changes it says so, and it can start again`() {
        show(FtpSamples.sharing)
        change(FtpSamples.off.with { copy(server = FtpServerState.Off(FtpOffReason.NetworkGone)) })

        compose.onNodeWithText("the Wi-Fi changed or went away", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Start sharing").assertIsEnabled()
    }

    @Test
    fun `a card that is out is told at Start`() {
        show(
            FtpSamples.off.with {
                copy(
                    server = FtpServerState.Off(FtpOffReason.FolderUnavailable),
                    folder = SharedFolderName(null, listOf("ROMs")),
                )
            },
        )

        compose.onNodeWithText("Put its card back in", substring = true).assertIsDisplayed()
        compose.onNodeWithText("ROMs (card not in)").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Start sharing").assertIsEnabled()
    }

    @Test
    fun `a no to Android's question is explained, with a way to the settings`() {
        show(FtpSamples.off.with { copy(server = FtpServerState.Off(FtpOffReason.NoLocalNetworkAccess)) })

        compose.onNodeWithText("Nearby devices", substring = true).assertIsDisplayed()
        compose.onNodeWithText("App settings").performClick()
        assertEquals(1, settingsOpened)
    }

    @Test
    fun `without a folder it asks for one first`() {
        show(FtpSamples.off.with { copy(folder = null) })

        compose.onNodeWithText("Start sharing").assertIsNotEnabled()
        compose.onNodeWithText("Choose a shared folder first.").assertIsDisplayed()
        compose.onNodeWithText("Shared folder").performScrollTo().performClick()
        assertEquals(listOf<FtpIntent>(FtpIntent.PickFolder), sent)
    }

    @Test
    fun `Allow changes is off at first and says what it allows`() {
        show(FtpSamples.sharing)

        compose.onNodeWithText("Allow changes").performScrollTo().assertIsOff()
        compose.onNodeWithText("can only open and copy", substring = true).assertExists()
        compose.onNodeWithText("Allow changes").performClick()
        assertEquals(listOf<FtpIntent>(FtpIntent.AllowChanges(true)), sent)

        change(state.with { copy(settings = settings.copy(allowsChanges = true)) })
        compose.onNodeWithText("Allow changes").assertIsOn()
        compose.onNodeWithText("add, replace, rename and delete", substring = true).assertExists()
    }

    @Test
    fun `the password is hidden until asked for, and then out of screenshots`() {
        show(FtpSamples.sharing)
        compose.onNodeWithContentDescription("Hidden").assertExists()
        assertEquals(false, isSecure())
        compose.onNodeWithContentDescription("Show password").performScrollTo().performClick()
        assertEquals(listOf<FtpIntent>(FtpIntent.ShowPassword(true)), sent)

        // The screen is out of screenshots before the password is there.
        change(FtpSamples.sharing.copy(password = ShownPassword()))
        assertEquals(true, isSecure())
        change(FtpSamples.sharing.copy(password = ShownPassword("k7m2pq9x")))
        compose.onNodeWithText("k7m2pq9x").assertExists()
        assertEquals(true, isSecure())

        change(FtpSamples.sharing)
        compose.onNodeWithText("k7m2pq9x").assertDoesNotExist()
        assertEquals(false, isSecure())
    }

    @Test
    fun `a copied password is marked as secret, and an address is not`() {
        show(FtpSamples.sharing)
        val clipboard = checkNotNull(compose.activity.getSystemService<ClipboardManager>())

        compose.onNodeWithContentDescription("Copy address").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("ftp://192.168.1.20:2121", clipboard.primaryClip?.getItemAt(0)?.text)
        assertEquals(null, clipboard.primaryClip?.description?.extras)

        change(state.copy(copying = PasswordCopy("k7m2pq9x")))
        assertEquals("k7m2pq9x", clipboard.primaryClip?.getItemAt(0)?.text)
        val extras = checkNotNull(clipboard.primaryClip?.description?.extras)
        assertTrue(extras.getBoolean(ClipDescription.EXTRA_IS_SENSITIVE))
        assertEquals(List(2) { FtpIntent.Copied(told = true) }, sent)
    }

    @Test
    fun `a port outside the range cannot be saved`() {
        show(FtpSamples.off)
        compose.onNodeWithText("Port").performScrollTo().performClick()
        val field = compose.onNodeWithContentDescription("Port")

        field.performTextReplacement("80")
        compose.onNodeWithText("Save").assertIsNotEnabled()
        field.performTextReplacement("2222")
        compose.onNodeWithText("Save").performClick()

        assertEquals(listOf<FtpIntent>(FtpIntent.PortChosen(2222)), sent)
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun `the folder, port and password cannot be changed while it is on`() {
        show(FtpSamples.sharing)

        compose.onNodeWithText("Shared folder").performScrollTo().performClick()
        compose.onNodeWithText("Port").performScrollTo().performClick()
        compose.onNodeWithText("New password").performScrollTo().performClick()

        assertEquals(emptyList<FtpIntent>(), sent)
        compose.onNodeWithText("Save").assertDoesNotExist()
    }

    @Test
    fun `touch focuses nothing at start`() {
        show(FtpSamples.off)
        compose.onNodeWithText("Start sharing").assertIsNotFocused()
    }

    @Test
    fun `a gamepad goes from Start through every control and back`() {
        show(FtpSamples.sharing, InputMode.Gamepad)
        compose.onNodeWithText("Stop sharing").assertIsFocused()

        val down =
            listOf("Copy address", "Copy user name", "Copy password").map { hasContentDescription(it) } +
                listOf("Allow changes", "Windows", "Mac", "Linux").map { hasText(it) }
        // The buttons are at the end of their rows, so Down reaches one of the two beside the password.
        down.forEachIndexed { i, row ->
            press(Key.DirectionDown)
            if (i == 2) {
                press(Key.DirectionLeft)
                compose.onNodeWithContentDescription("Show password").assertIsFocused()
                press(Key.DirectionRight)
            }
            compose.onNode(row and isFocused()).assertIsDisplayed()
        }
        repeat(down.size) { press(Key.DirectionUp) }
        compose.onNodeWithText("Stop sharing").assertIsFocused()
        compose.onNodeWithText("Sharing is on").assertIsDisplayed()
        press(Key.DirectionUp)
        compose.onNodeWithContentDescription("Back").assertIsFocused()
    }

    @Test
    fun `a gamepad reaches what can be changed while it is off`() {
        show(FtpSamples.off, InputMode.Gamepad)
        compose.onNodeWithText("Start sharing").assertIsFocused()

        listOf("Shared folder", "Allow changes", "Port", "New password", "Windows").forEach {
            press(Key.DirectionDown)
            compose.onNode(hasText(it) and isFocused()).assertIsDisplayed()
        }
        press(Key.DirectionUp)
        press(Key.DirectionCenter)
        assertEquals(listOf<FtpIntent>(FtpIntent.NewPassword), sent)
    }

    @Test
    fun `the focus stays on the button, or goes to the folder when that is off`() {
        show(FtpSamples.sharing, InputMode.Gamepad)
        change(FtpSamples.off)
        compose.onNodeWithText("Start sharing").assertIsFocused()

        change(FtpSamples.noWifi)
        press(Key.DirectionDown)
        compose.onNode(hasText("Shared folder") and isFocused()).assertExists()
    }

    @Test
    fun `without Wi-Fi a gamepad starts on the folder`() {
        show(FtpSamples.noWifi, InputMode.Gamepad)
        compose.onNode(hasText("Shared folder") and isFocused()).assertExists()
    }

    @Test
    fun `a gamepad picks a folder and is back on its row`() {
        show(FtpSamples.off, InputMode.Gamepad)
        change(FtpSamples.picking)
        compose.onNode(hasText("Movies") and isFocused()).assertExists()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        compose.onNodeWithText("Share this folder").assertIsFocused()
        press(Key.DirectionCenter)
        val music = checkNotNull(checkNotNull(FtpSamples.picking.picker).folder).child("Music")
        assertEquals(
            listOf<FtpIntent>(
                FtpIntent.Picker(PickerIntent.Open(music)),
                FtpIntent.Picker(PickerIntent.Choose),
            ),
            sent,
        )

        change(FtpSamples.off)
        compose.onNode(hasText("Shared folder") and isFocused()).assertExists()
    }

    @Test
    fun `two folders with the same name are two rows`() {
        val picker = checkNotNull(FtpSamples.picking.picker)
        val twins = listOf("1", "2").map { Entry("Photos", Entry.Kind.Folder, ref = ProviderRef(it)) }
        val shown = picker.copy(listing = Listing(twins, complete = true))
        show(FtpSamples.picking.copy(picker = shown), InputMode.Gamepad)

        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        val second = checkNotNull(picker.folder).child("Photos", ProviderRef("2"))
        assertEquals(listOf<FtpIntent>(FtpIntent.Picker(PickerIntent.Open(second))), sent)
    }

    @Test
    fun `the focus stays on its folder when another comes before it`() {
        show(FtpSamples.picking, InputMode.Gamepad)
        press(Key.DirectionDown)
        compose.onNode(hasText("Music") and isFocused()).assertExists()

        val picker = checkNotNull(FtpSamples.picking.picker)
        val more = listOf(Entry("Alarms", Entry.Kind.Folder)) + picker.folders
        change(FtpSamples.picking.copy(picker = picker.copy(listing = Listing(more, complete = true))))

        compose.onNode(hasText("Music") and isFocused()).assertExists()
    }

    @Test
    fun `back in the picker goes up`() {
        show(FtpSamples.picking)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithContentDescription("Back").performClick()

        assertEquals(List(2) { FtpIntent.Picker(PickerIntent.Up) }, sent)
    }
}
