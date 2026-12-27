package io.github.ctorres345.hemisphere.feature.browser.breadcrumbs

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.test.core.app.ApplicationProvider
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The breadcrumb row on screen: taps, the long-press copy, scrolling and disabled crumbs. */
@RunWith(RobolectricTestRunner::class)
// Real text widths: the default mode draws letters so narrow that no path is long.
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class BreadcrumbsTest : BrowserViewModelFixture() {
    @get:Rule
    val compose = createComposeRule()

    private val card = Volume(VolumeId("v"), "SD card", Volume.Kind.SdCard)
    private val root = FsPath.root(card.id)
    private val roms = root.child("ROMs")
    private val gba = roms.child("GBA")
    private val deep = (1..12).fold(root) { path, n -> path.child("Folder number $n") }

    private val opened = mutableListOf<FsPath>()
    private var copies = 0

    private fun show(
        folder: FsPath,
        volume: Volume? = card,
        modifier: Modifier = Modifier,
    ) = compose.setContent { HemisphereTheme { Row(folder, volume, modifier) } }

    @Composable
    private fun Row(
        folder: FsPath,
        volume: Volume?,
        modifier: Modifier = Modifier,
    ) = Breadcrumbs(HeaderInfo(crumbsOf(folder, volume), volume?.kind, items = 3), onOpen = {
        opened += it
    }, onPathCopied = { copies++ }, modifier = modifier)

    private fun clipboardText(): String? {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        return clip?.getItemAt(0)?.text?.toString()
    }

    @Test
    fun `a tap opens that crumb's folder`() {
        show(gba)

        compose.onNodeWithText("ROMs").performClick()
        compose.onNodeWithText("SD card").performClick()

        assertEquals(listOf(roms, root), opened)
    }

    @Test
    fun `only the folders above show, with the number of items at the end`() {
        show(gba)

        compose.onNodeWithText("GBA").assertDoesNotExist()
        val count = compose.onNodeWithText("3 items").assertIsDisplayed().getBoundsInRoot()
        assertTrue(count.left > compose.onNodeWithText("ROMs").getBoundsInRoot().right)
    }

    @Test
    fun `at the root of a storage the row says what storage it is`() {
        show(root)

        compose.onNodeWithText("Removable storage").assertIsDisplayed()
        compose.onNodeWithText("SD card").assertDoesNotExist()
    }

    @Test
    fun `TalkBack reads the whole path on the row`() {
        show(gba)

        compose.onNodeWithContentDescription("Path: SD card, ROMs, GBA").assertIsDisplayed()
    }

    @Test
    fun `a volume with no known name shows as Storage`() {
        show(roms, volume = null)

        compose.onNodeWithText("Storage").assertIsDisplayed()
    }

    @Test
    fun `a key press moves focus along the crumbs`() {
        compose.setContent {
            CompositionLocalProvider(LocalInputModeManager provides KeyboardMode) { HemisphereTheme { Row(gba, card) } }
        }

        compose.onNodeWithText("SD card").requestFocus().assertIsFocused()
        compose.onNodeWithText("SD card").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("ROMs").assertIsFocused().performKeyInput { pressKey(Key.Enter) }

        assertEquals(listOf(roms), opened)
    }

    @Test
    fun `without a grant the crumbs show but cannot be tapped`() {
        show(gba, card.copy(access = Volume.Access.NeedsGrant))

        listOf("SD card", "ROMs").forEach {
            compose.onNodeWithText(it).assertIsDisplayed().assertIsNotEnabled()
        }
        compose.onNodeWithText("ROMs").performTouchInput { click() }
        assertEquals(emptyList<FsPath>(), opened)
    }

    @Test
    fun `a long path starts at its end, and scrolls back to the volume`() {
        show(deep)

        compose.onNodeWithText("Folder number 11").assertIsDisplayed()
        compose.onNodeWithText("SD card").assertIsNotDisplayed()

        compose.onNodeWithText("SD card").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `a new folder and a narrower pane both show the end again`() {
        var folder by mutableStateOf(deep)
        var width by mutableStateOf(Dp(400f))
        compose.setContent { HemisphereTheme { Row(folder, card, Modifier.width(width)) } }
        compose.onNodeWithText("SD card").performScrollTo()

        folder = deep.child("Last")
        compose.onNodeWithText("Folder number 12").assertIsDisplayed()

        width = Dp(240f)
        compose.onNodeWithText("Folder number 12").assertIsDisplayed()
    }

    @Test
    fun `a long-press on a crumb copies the full path and opens nothing`() {
        show(gba)

        compose.onNodeWithText("ROMs").performTouchInput { longClick() }
        compose.waitForIdle()

        assertEquals("SD card/ROMs/GBA", clipboardText())
        assertEquals(emptyList<FsPath>(), opened)
        assertEquals("Android 13 and up confirms a copy itself", 0, copies)
    }

    @Test
    fun `a long-press beside the crumbs, or on a disabled one, copies the path too`() {
        var folder by mutableStateOf(gba)
        val locked = card.copy(access = Volume.Access.NeedsGrant)
        compose.setContent { HemisphereTheme { Row(folder, locked) } }

        compose.onNodeWithContentDescription("Path: SD card, ROMs, GBA").performTouchInput { longClick(centerRight) }
        compose.waitForIdle()
        assertEquals("SD card/ROMs/GBA", clipboardText())

        folder = roms
        compose.onNodeWithText("SD card").performTouchInput { longClick() }
        compose.waitForIdle()
        assertEquals("SD card/ROMs", clipboardText())
    }

    @Test
    @Config(sdk = [32])
    fun `before Android 13 the app says the path was copied`() {
        show(gba)

        compose.onNodeWithText("ROMs").performTouchInput { longClick() }
        compose.waitForIdle()

        assertEquals("SD card/ROMs/GBA", clipboardText())
        assertEquals(1, copies)
    }

    @Test
    fun `on the Browser screen, storage the app may not read shows disabled crumbs`() {
        val state =
            BrowserUiState(
                panes =
                    mapOf(
                        PaneId.Left to
                            PaneState(
                                listOf(
                                    TabState(
                                        backStack = listOf(roms),
                                        listing = Listing(emptyList(), complete = true, FsError.AccessDenied),
                                    ),
                                ),
                            ),
                    ),
            )
        compose.setContent { HemisphereTheme { BrowserScreen(state = state, onIntent = {}) } }

        compose.onNodeWithText("Storage").assertIsDisplayed().assertIsNotEnabled()
    }

    @Test
    fun `TalkBack can copy the path without a grant`() {
        show(gba, card.copy(access = Volume.Access.NeedsGrant))

        compose
            .onNodeWithContentDescription("Path: SD card, ROMs, GBA")
            .performSemanticsAction(SemanticsActions.OnLongClick)
        compose.waitForIdle()

        assertEquals("SD card/ROMs/GBA", clipboardText())
    }

    @Test
    fun `on the Browser screen a crumb opens its folder, and back returns to where the user was`() {
        provider.addFolder(home, folder("Music"))
        provider.addFolder(music, *(1..60).map { file("Song %02d.mp3".format(it)) }.toTypedArray())
        val viewModel = viewModel()
        compose.setContent {
            HemisphereTheme {
                val state by viewModel.state.collectAsState()
                BrowserScreen(state = state, onIntent = viewModel::onIntent)
            }
        }
        compose.onNodeWithText("Music").performClick()
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Song 45.mp3"))

        compose.onNode(hasText("Test volume") and hasClickAction()).assertIsEnabled().performClick()
        compose.waitForIdle()

        assertEquals(home, viewModel.tab.folder)
        assertEquals(listOf(home, music, home), viewModel.tab.backStack)
        assertEquals(
            listOf("Music"),
            viewModel.tab.listing.entries
                .map { it.name },
        )

        compose.runOnIdle { viewModel.send(PaneIntent.Back) }

        compose.onNodeWithText("Song 45.mp3").assertIsDisplayed()
        compose.onNodeWithText("Song 01.mp3").assertDoesNotExist()
    }
}
