package io.github.ctorres345.hemisphere.feature.browser.gamepad

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** HEM-125: after Retry the focus stays in the pane where it was pressed. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class RetryFocusTest : GamepadScreenFixture() {
    private val retry = compose.onNode(hasText("Retry") and hasClickAction())
    private val song get() = compose.onNodeWithText("song.mp3")
    private val places = SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Places")

    @Test
    fun `a folder that loads after Retry has the focus on its first row, in either pane`() {
        show()
        PaneId.entries.forEach { pane ->
            openFailing(pane)

            press(KeyEvent.KEYCODE_BUTTON_A)

            song.assertIsFocused()
            assertEquals(pane, viewModel.state.value.shell.activePane)
            press(KeyEvent.KEYCODE_BUTTON_B)
        }
    }

    @Test
    fun `the focus never passes through Places, also when the folder is slow`() {
        show()
        openFailing(PaneId.Right)
        val stall = provider.stallNext(FsCall.List)
        watchingPlaces {
            hold(KeyEvent.KEYCODE_BUTTON_A)
            letGo(KeyEvent.KEYCODE_BUTTON_A)
        }
        watchingPlaces {
            stall.release()
        }
        settle()

        song.assertIsFocused()
        assertEquals(PaneId.Right, viewModel.state.value.shell.activePane)
    }

    @Test
    fun `in Single, a folder that loads after Retry has the focus on its first row`() {
        show()
        press(KeyEvent.KEYCODE_BUTTON_SELECT)
        openFailing(PaneId.Left)

        press(KeyEvent.KEYCODE_BUTTON_A)

        song.assertIsFocused()
    }

    @Test
    fun `a Retry that fails again keeps the focus, in either pane`() {
        show()
        PaneId.entries.forEach { pane ->
            openFailing(pane)
            provider.failNext(FsCall.List, FsError.Io("disk"))

            press(KeyEvent.KEYCODE_BUTTON_A)

            retry.assertIsFocused()
            assertEquals(pane, viewModel.state.value.shell.activePane)
            press(KeyEvent.KEYCODE_BUTTON_B)
        }
    }

    @Test
    fun `a folder found empty after Retry leaves the focus in its pane`() {
        show()
        openFailing(PaneId.Right)
        runBlocking { provider.delete(music.child("song.mp3")) }

        press(KeyEvent.KEYCODE_BUTTON_A)

        compose.onNodeWithText("This folder is empty", substring = true).assertExists()
        // The pane holds the focus as a whole, which no node shows: Up goes on to its own header from there.
        press(KeyEvent.KEYCODE_DPAD_UP)
        compose.onNode(isFocused() and hasAnyAncestor(paneCalled(PaneId.Right))).assertExists()
        assertEquals(PaneId.Right, viewModel.state.value.shell.activePane)
    }

    @Test
    fun `a card that comes back shows its folder where the user was, with the focus on that row`() {
        val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)
        // Without storage access: home itself cannot be read, so a pane whose card is out stays there.
        val internal = Volume(home.volume, "Internal storage", Volume.Kind.Internal)
        val cardProvider = InMemoryProvider()
        cardProvider.addFolder(card.root(), *files(*Array(60) { "f%02d.txt".format(it) }))
        volumes.mount(internal.copy(access = Volume.Access.NeedsGrant), provider)
        volumes.mount(card, cardProvider)
        show()
        press(KeyEvent.KEYCODE_BUTTON_R1)
        viewModel.onIntent(BrowserIntent.OpenPlace(card.id, leaving = null))
        settle()
        compose.onNodeWithText("f00.txt").requestFocus()
        repeat(4) { page(down = true) }
        val before = focusedFile()

        volumes.unmount(card.id)
        settle()
        compose.onNodeWithText("This storage isn't available. Is it still connected?").assertExists()
        retry.assertIsFocused()
        watchingPlaces { volumes.mount(card, cardProvider) }
        settle()

        assertEquals(before, focusedFile())
        assertEquals(PaneId.Right, viewModel.state.value.shell.activePane)
    }

    @Test
    fun `a card that comes back in the other pane does not take the focus`() {
        val card = Volume(VolumeId("1234-ABCD"), "SD card", Volume.Kind.SdCard)
        val internal = Volume(home.volume, "Internal storage", Volume.Kind.Internal)
        val cardProvider = InMemoryProvider().apply { addFolder(card.root(), file("rom.gba", size = 1)) }
        volumes.mount(card, cardProvider)
        show()
        press(KeyEvent.KEYCODE_BUTTON_R1)
        viewModel.onIntent(BrowserIntent.OpenPlace(card.id, leaving = null))
        settle()
        volumes.mount(internal.copy(access = Volume.Access.NeedsGrant), provider)
        settle()
        compose.onNodeWithText("rom.gba").requestFocus()
        press(KeyEvent.KEYCODE_BUTTON_L1)

        volumes.unmount(card.id)
        settle()
        volumes.mount(card, cardProvider)
        settle()

        compose.onNodeWithText("rom.gba").assertExists()
        assertEquals(PaneId.Left, viewModel.state.value.shell.activePane)
    }

    private fun focusedFile(): String =
        compose
            .onNode(isFocused() and hasText(".txt", substring = true))
            .fetchSemanticsNode()
            .config[SemanticsProperties.Text]
            .first()
            .text

    /** Opens Music in [pane], which fails to load: Retry has the focus. */
    private fun openFailing(pane: PaneId) {
        compose
            .onAllNodes(hasText("Music") and hasClickAction())
            .let { if (dual) it[pane.ordinal] else it[0] }
            .requestFocus()
        provider.failNext(FsCall.List, FsError.Io("disk"))
        press(KeyEvent.KEYCODE_BUTTON_A)
        retry.requestFocus()
        settle()
        retry.assertIsFocused()
    }

    private fun watchingPlaces(action: () -> Unit) {
        compose.mainClock.autoAdvance = false
        action()
        repeat(FRAMES) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNode(isFocused() and hasAnyAncestor(places)).assertDoesNotExist()
        }
        compose.mainClock.autoAdvance = true
        settle()
    }

    private companion object {
        const val FRAMES = 6
    }
}
