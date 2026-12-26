package io.github.ctorres345.hemisphere.feature.browser.places

import android.view.View
import android.view.ViewTreeObserver.OnTouchModeChangeListener
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.domain.files.Place
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.feature.browser.BrowserExits
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserResult
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.isFromUser
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneResult
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.ScrollAnchor
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import io.github.ctorres345.hemisphere.feature.browser.reduce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The drawer and the rail on screen: opening, closing, choosing, and the D-pad. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class PlacesScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val intents = mutableListOf<BrowserIntent>()
    private lateinit var view: View
    private var trash = 0
    private var settings = 0
    private var ftp = 0
    private var storageGrants = 0
    private val sdCard = VolumeId("sd")

    private var state by mutableStateOf(PlacesSamples.state(PaneLayout.Single))
    private var mode by mutableStateOf(InputMode.Touch)

    private fun show(
        layout: PaneLayout,
        mode: InputMode = InputMode.Touch,
        access: Volume.Access = Volume.Access.Ready,
    ) {
        state = PlacesSamples.state(layout, access)
        this.mode = mode
        compose.setContent {
            CompositionLocalProvider(LocalInputMode provides this.mode) {
                view = LocalView.current
                val modes = LocalInputModeManager.current
                val showsFocus = LocalInputMode.current.showsFocus
                LaunchedEffect(modes, showsFocus) { if (showsFocus) modes.requestInputMode(Keyboard) }
                HemisphereTheme {
                    BrowserScreen(
                        state = state,
                        onIntent = ::recordAndReduce,
                        exits =
                            BrowserExits(
                                onOpenTrash = { trash++ },
                                onOpenFtp = { ftp++ },
                                onOpenSettings = { settings++ },
                                onGrantStorage = { storageGrants++ },
                            ),
                    )
                }
            }
        }
        compose.waitForIdle()
        intents.clear()
    }

    private fun recordAndReduce(intent: BrowserIntent) {
        if (intent.isFromUser) intents += intent
        val result =
            when (intent) {
                is BrowserIntent.Activate -> BrowserResult.Activated(intent.pane)
                is BrowserIntent.OpenPlace -> opened(state.shell.activePane, intent.folder, intent.leaving)
                is BrowserIntent.Pane -> resultOf(intent)
                else -> null
            }
        if (result != null) state = reduce(state, result)
    }

    private fun resultOf(intent: BrowserIntent.Pane): BrowserResult? {
        val open = intent.intent as? PaneIntent.OpenEntry ?: return null
        return opened(intent.pane, open.from.child(open.entry.name), open.leaving)
    }

    private fun opened(
        pane: PaneId,
        folder: FsPath,
        leaving: ScrollAnchor?,
    ) = BrowserResult.Pane(pane, PaneResult.Opened(folder, leaving))

    private fun rootOf(volume: VolumeId) =
        state.places
            .first { it.volume.id == volume }
            .volume
            .root()

    private fun pullOut(volume: VolumeId) {
        val left = state.places.filter { it.volume.id != volume }
        state = reduce(state, BrowserResult.PlacesChanged(left, PlacesSamples.home))
        compose.waitForIdle()
    }

    /** What a finger-down does on a device: Android tells the Compose view, and `MainActivity` the app. */
    private fun switchToTouch() {
        compose.runOnUiThread { (view as OnTouchModeChangeListener).onTouchModeChanged(true) }
        mode = InputMode.Touch
    }

    private fun activate(pane: PaneId) {
        state = reduce(state, BrowserResult.Activated(pane))
        compose.waitForIdle()
    }

    private fun list(vararg folders: String) = listIn(state.shell.activePane, *folders)

    private fun listIn(
        pane: PaneId,
        vararg folders: String,
    ) {
        val folder =
            state.panes
                .getValue(pane)
                .tab.folder
        val listing = Listing(folders.map { Entry(it, Entry.Kind.Folder) }, complete = true, sort = FolderSort.DEFAULT)
        state = reduce(state, BrowserResult.Pane(pane, PaneResult.ListingChanged(folder, listing)))
        compose.waitForIdle()
    }

    private fun setPlaces(places: List<Place>) {
        state = state.copy(places = places)
        compose.waitForIdle()
    }

    private fun press(key: Key) {
        compose.onRoot().performKeyInput { pressKey(key) }
        compose.waitForIdle()
    }

    private fun systemBack() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun openDrawerWithoutTouch() {
        compose.onNodeWithContentDescription("Places").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun tap(description: String) {
        compose.onNodeWithContentDescription(description).performClick()
        compose.waitForIdle()
    }

    /** The row in Places: a pane's breadcrumb can have the same label. */
    private fun clickableRow(label: String) = compose.onNode(hasText(label) and hasClickAction() and inPlaces)

    private val inPlaces =
        hasAnyAncestor(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "Places"))

    private fun opened() = intents.filterIsInstance<BrowserIntent.OpenPlace>().map { it.folder.volume }

    @Test
    fun `the drawer opens a place and closes`() {
        show(PaneLayout.Single)
        tap("Places")
        assertTrue(BrowserIntent.PlacesShown in intents)

        clickableRow("SD card").performClick()

        assertEquals(listOf(sdCard), opened())
        clickableRow("SD card").assertDoesNotExist()
    }

    @Test
    fun `a place remembers where the list was`() {
        show(PaneLayout.Single)
        tap("Places")
        clickableRow("SD card").performClick()

        val leaving = intents.filterIsInstance<BrowserIntent.OpenPlace>().single().leaving
        assertEquals("entry:Folder:name:Albums", leaving?.firstVisibleRow)
    }

    @Test
    fun `system back closes the drawer`() {
        show(PaneLayout.Single)
        tap("Places")

        systemBack()

        clickableRow("SD card").assertDoesNotExist()
        assertTrue(intents.none { it is BrowserIntent.Pane })
    }

    @Test
    fun `Trash, Share over Wi-Fi and Settings open from the drawer`() {
        show(PaneLayout.Single)
        tap("Places")
        clickableRow("Trash").performClick()
        tap("Places")
        clickableRow("Share over Wi-Fi").performClick()
        tap("Places")
        clickableRow("Settings").performClick()

        assertEquals(listOf(1, 1, 1), listOf(trash, ftp, settings))
    }

    @Test
    fun `the D-pad stays in the open drawer`() {
        show(PaneLayout.Single, InputMode.Gamepad)
        openDrawerWithoutTouch()
        clickableRow("Internal storage").assertIsFocused()

        repeat(6) { press(Key.DirectionDown) }
        clickableRow("Settings").assertIsFocused()
        press(Key.DirectionRight)
        clickableRow("Settings").assertIsFocused()
    }

    @Test
    fun `closing the drawer gives focus back to its button`() {
        show(PaneLayout.Single, InputMode.Gamepad)
        openDrawerWithoutTouch()

        systemBack()

        compose.onNodeWithContentDescription("Places").assertIsFocused()
    }

    @Test
    fun `a tap expands the rail, and the next one opens the place`() {
        show(PaneLayout.Dual)
        tap("SD card")
        assertEquals(emptyList<VolumeId>(), opened())
        assertTrue(BrowserIntent.PlacesShown in intents)

        clickableRow("SD card").assertIsDisplayed().performClick()

        assertEquals(listOf(sdCard), opened())
        clickableRow("SD card").assertDoesNotExist()
    }

    @Test
    fun `a touch on the rail the gamepad expanded opens the place`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithContentDescription("SD card").requestFocus()

        clickableRow("SD card").performTouchInput { down(center) }
        switchToTouch()
        compose.waitForIdle()
        clickableRow("SD card").assertIsNotFocused()
        clickableRow("SD card").performTouchInput { up() }
        compose.waitForIdle()

        assertEquals(listOf(sdCard), opened())
    }

    @Test
    fun `a tap outside only closes the expanded rail`() {
        show(PaneLayout.Dual)
        tap("SD card")
        intents.clear()

        compose.onRoot().performTouchInput { click(Offset(width * 0.75f, height * 0.4f)) }

        clickableRow("SD card").assertDoesNotExist()
        assertEquals(emptyList<BrowserIntent>(), intents)
    }

    @Test
    fun `the D-pad reaches the rail from a pane, and a place opens with focus on its first row`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("Albums").requestFocus()

        press(Key.DirectionLeft)
        clickableRow("SD card").assertIsDisplayed()
        clickableRow("SD card").requestFocus()
        press(Key.DirectionCenter)
        list("Bios", "Games")

        assertEquals(listOf(sdCard), opened())
        clickableRow("SD card").assertDoesNotExist()
        compose.onNodeWithText("Bios").assertIsFocused()
    }

    @Test
    fun `a place opened from the drawer has focus on its first row`() {
        show(PaneLayout.Single, InputMode.Gamepad)
        openDrawerWithoutTouch()
        clickableRow("SD card").requestFocus()
        press(Key.DirectionCenter)
        list("Bios", "Games")

        compose.onNodeWithText("Bios").assertIsFocused()
    }

    @Test
    fun `a place listed while the drawer still slides out keeps focus on its first row`() {
        show(PaneLayout.Single, InputMode.Gamepad)
        openDrawerWithoutTouch()
        clickableRow("SD card").requestFocus()
        compose.mainClock.autoAdvance = false

        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.mainClock.advanceTimeByFrame()
        list("Bios", "Games")
        repeat(4) { compose.mainClock.advanceTimeByFrame() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()

        compose.onNodeWithText("Bios").assertIsFocused()
    }

    @Test
    fun `an empty place opened from the drawer has focus on the Places button`() {
        show(PaneLayout.Single, InputMode.Gamepad)
        openDrawerWithoutTouch()
        clickableRow("SD card").requestFocus()
        press(Key.DirectionCenter)
        list()

        compose.onNodeWithContentDescription("Places").assertIsFocused()
    }

    @Test
    fun `an empty place opened from the rail leaves the rail collapsed`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithContentDescription("SD card").requestFocus()
        press(Key.DirectionCenter)
        list()

        assertEquals(listOf(sdCard), opened())
        clickableRow("SD card").assertDoesNotExist()
    }

    @Test
    // 420dpi rounds the header's button a pixel wider than the rows are inset; hdpi does not.
    @Config(qualifiers = "w960dp-h540dp-land-420dpi")
    fun `the D-pad goes from a row to the row beside it in the other pane`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("Download").requestFocus()

        press(Key.DirectionRight)
        compose.onNodeWithText("Saves").assertIsFocused()

        press(Key.DirectionLeft)
        compose.onNodeWithText("Download").assertIsFocused()
    }

    @Test
    fun `the D-pad reaches an empty pane in Dual`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        state = state.copy(shell = state.shell.copy(activePane = PaneId.Right))
        list()
        state = state.copy(shell = state.shell.copy(activePane = PaneId.Left))
        compose.onNodeWithText("Albums").requestFocus()
        intents.clear()

        press(Key.DirectionRight)

        assertEquals(listOf<BrowserIntent>(BrowserIntent.Activate(PaneId.Right)), intents)
    }

    @Test
    fun `a folder opened in either pane keeps that pane active, with focus on its first row`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        listOf(PaneId.Right to "ROMs", PaneId.Left to "Albums").forEach { (pane, folder) ->
            compose.onNodeWithText(folder).requestFocus()
            press(Key.DirectionCenter)
            assertEquals(
                folder,
                state.panes
                    .getValue(pane)
                    .tab.folder.name,
            )
            assertEquals(pane, state.shell.activePane)

            listIn(pane, "In $folder")
            compose.onNodeWithText("In $folder").assertIsFocused()
            assertEquals(pane, state.shell.activePane)
        }
    }

    @Test
    fun `Back in the right pane keeps it active, with focus on the folder it left`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("Saves").requestFocus()
        press(Key.DirectionCenter)
        listIn(PaneId.Right, "GBA")

        state = reduce(state, BrowserResult.Pane(PaneId.Right, PaneResult.WentBack))
        compose.waitForIdle()
        listIn(PaneId.Right, "ROMs", "Saves")

        assertEquals(PaneId.Right, state.shell.activePane)
        compose.onNodeWithText("Saves").assertIsFocused()
    }

    @Test
    fun `a card pulled out of the right pane leaves it active, with focus on home's first row`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("ROMs").requestFocus()

        pullOut(VolumeId("usb"))
        listIn(PaneId.Right, "Alarms")

        assertEquals(PaneId.Right, state.shell.activePane)
        compose.onNodeWithText("Alarms").assertIsFocused()
    }

    @Test
    fun `a place chosen for the right pane opens there and keeps it active`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        activate(PaneId.Right)
        compose.onNodeWithContentDescription("SD card").requestFocus()
        press(Key.DirectionCenter)

        listIn(PaneId.Right, "Bios")

        assertEquals(PaneId.Right, state.shell.activePane)
        compose.onNodeWithText("Bios").assertIsFocused()
    }

    @Test
    fun `a card pulled out while the rail has focus leaves the right pane active`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        activate(PaneId.Right)
        compose.onNodeWithContentDescription("SD card").requestFocus()

        pullOut(sdCard)

        assertEquals(PaneId.Right, state.shell.activePane)
        clickableRow("Internal storage").assertIsFocused()
    }

    @Test
    fun `focus goes from the rail to the left pane, then the right one`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        clickableRow("Settings").assertDoesNotExist()
        compose.onNodeWithContentDescription("Settings").requestFocus()

        tabThroughHeader(PaneId.Left)
        press(Key.Tab)
        compose.onNodeWithText("Albums").assertIsFocused()
        press(Key.Tab)
        tabThroughHeader(PaneId.Right)
        press(Key.Tab)
        compose.onNodeWithText("ROMs").assertIsFocused()
    }

    private fun tabThroughHeader(pane: PaneId) =
        listOf("Search this folder", "Sort", "More actions").forEach { button ->
            press(Key.Tab)
            compose.onAllNodesWithContentDescription(button)[pane.ordinal].assertIsFocused()
        }

    @Test
    fun `Dual has no top bar, and the rail has the layout switch`() {
        show(PaneLayout.Single)
        compose.onNodeWithContentDescription("Switch to Dual").assertIsDisplayed()

        state = state.copy(shell = state.shell.copy(layout = PaneLayout.Dual))
        compose.waitForIdle()

        compose.onNodeWithContentDescription("Switch to Dual").assertDoesNotExist()
        compose.onNodeWithContentDescription("Switch to Single").assertIsDisplayed()
        compose.onAllNodesWithContentDescription("Sort").assertCountEquals(PaneId.entries.size)
    }

    @Test
    fun `one tap on the rail's layout switch goes to Single`() {
        show(PaneLayout.Dual)

        tap("Switch to Single")

        assertEquals(listOf<BrowserIntent>(BrowserIntent.ToggleLayout), intents)
    }

    @Test
    fun `switching to Single from the rail with a gamepad puts focus in the list`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithContentDescription("Switch to Single").requestFocus()

        press(Key.DirectionCenter)
        state = state.copy(shell = state.shell.copy(layout = PaneLayout.Single))
        compose.waitForIdle()

        compose.onNodeWithText("Albums").assertIsFocused()
    }

    @Test
    fun `a sort menu open on a removed card does not come back over home`() {
        show(PaneLayout.Single)
        state = reduce(state, opened(PaneId.Left, rootOf(sdCard), leaving = null))
        list("Games")
        tap("Sort")
        compose.onNodeWithText("Ascending").assertIsDisplayed()

        pullOut(sdCard)
        list("Albums")

        compose.onNodeWithText("Ascending").assertDoesNotExist()
    }

    @Test
    fun `focus stays in the drawer when its card is granted, then pulled out`() {
        show(PaneLayout.Single, InputMode.Gamepad, Volume.Access.NeedsGrant)
        openDrawerWithoutTouch()
        clickableRow("Grant access to SD card").requestFocus()
        press(Key.DirectionCenter)

        setPlaces(PlacesSamples.state(PaneLayout.Single).places)
        clickableRow("Internal storage").assertIsFocused()

        clickableRow("SD card").requestFocus()
        setPlaces(state.places.filter { it.volume.id != sdCard })
        clickableRow("Internal storage").assertIsFocused()
    }

    @Test
    fun `focus stays in the rail when its card is granted, then pulled out`() {
        show(PaneLayout.Dual, InputMode.Gamepad, Volume.Access.NeedsGrant)
        compose.onNodeWithContentDescription("Grant access to SD card").requestFocus()

        setPlaces(PlacesSamples.state(PaneLayout.Dual).places)
        clickableRow("Internal storage").assertIsFocused()

        clickableRow("SD card").requestFocus()
        setPlaces(state.places.filter { it.volume.id != sdCard })
        clickableRow("Internal storage").assertIsFocused()
    }

    @Test
    fun `a card pulled out while a pane has focus leaves the focus there`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("Download").requestFocus()

        setPlaces(state.places.filter { it.volume.id != sdCard })

        compose.onNodeWithText("Download").assertIsFocused()
    }

    @Test
    fun `a place listed after the user moved to the other pane does not take focus later`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithContentDescription("SD card").requestFocus()
        press(Key.DirectionCenter)
        activate(PaneId.Right)
        compose.onNodeWithText("Saves").requestFocus()
        listIn(PaneId.Left, "Bios", "Games")

        activate(PaneId.Left)
        compose.onNodeWithText("Games").requestFocus()
        compose.waitForIdle()

        compose.onNodeWithText("Games").assertIsFocused()
    }

    @Test
    fun `a gamepad that takes over from touch gets focus in the open drawer`() {
        show(PaneLayout.Single)
        openDrawerWithoutTouch()

        mode = InputMode.Gamepad
        compose.waitForIdle()

        clickableRow("Internal storage").assertIsFocused()
    }

    @Test
    fun `a drawer open when the layout switches to Dual is closed on the way back`() {
        show(PaneLayout.Single)
        tap("Places")

        listOf(PaneLayout.Dual, PaneLayout.Single).forEach {
            state = state.copy(shell = state.shell.copy(layout = it))
            compose.waitForIdle()
        }

        clickableRow("SD card").assertDoesNotExist()
    }

    @Test
    @Config(qualifiers = "w640dp-h300dp-land-hdpi")
    fun `Settings stays in reach on a small handheld with many volumes`() {
        show(PaneLayout.Dual)
        val usb = state.places.last()
        setPlaces(List(12) { usb.copy(volume = usb.volume.copy(id = VolumeId("usb$it"))) })

        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
    }

    @Test
    fun `the place the active pane shows is selected`() {
        show(PaneLayout.Single)
        tap("Places")

        clickableRow("Internal storage").assertIsSelected()
    }

    @Test
    fun `a pane keeps its scroll position when a removed card leaves its history`() {
        show(PaneLayout.Single)
        val card = state.places.first { it.volume.id == sdCard }
        val home = PlacesSamples.home
        val names = List(60) { "Folder $it" }
        val tab =
            TabState(
                backStack = listOf(home, card.volume.root(), home.child("Music")),
                listing = Listing(names.map { Entry(it, Entry.Kind.Folder) }, complete = true),
            )
        state = state.copy(panes = state.panes + (PaneId.Left to PaneState(listOf(tab))))
        compose.waitForIdle()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(40)

        state = reduce(state, BrowserResult.PlacesChanged(state.places - card, home))
        compose.waitForIdle()

        assertEquals(
            listOf(home, home.child("Music")),
            state.panes
                .getValue(PaneId.Left)
                .tab.backStack,
        )
        compose.onNodeWithText("Folder 40").assertIsDisplayed()
    }

    @Test
    fun `the D-pad leaves the rail to the right, and it collapses`() {
        show(PaneLayout.Dual, InputMode.Gamepad)
        compose.onNodeWithText("Albums").requestFocus()
        press(Key.DirectionLeft)

        press(Key.DirectionRight)

        clickableRow("SD card").assertDoesNotExist()
    }

    @Test
    fun `a card without a grant offers only Grant access`() {
        show(PaneLayout.Single, access = Volume.Access.NeedsGrant)
        tap("Places")
        clickableRow("SD card").assertDoesNotExist()

        clickableRow("Grant access to SD card").performClick()

        assertEquals(
            sdCard,
            intents
                .filterIsInstance<BrowserIntent.RequestGrant>()
                .single()
                .volume.id,
        )
        clickableRow("Grant access to SD card").assertIsDisplayed()
    }

    @Test
    fun `internal storage without access offers Grant access, which asks for storage access and no folder`() {
        show(PaneLayout.Single)
        state = PlacesSamples.state(PaneLayout.Single, internalAccess = Volume.Access.NeedsGrant)
        tap("Places")
        clickableRow("Internal storage").assertDoesNotExist()

        clickableRow("Grant access to Internal storage").performClick()

        assertEquals(1, storageGrants)
        assertTrue(intents.none { it is BrowserIntent.RequestGrant })
        clickableRow("Grant access to Internal storage").assertIsDisplayed()
    }

    @Test
    fun `a card that is read-only opens, and offers Grant access too`() {
        show(PaneLayout.Single, access = Volume.Access.ReadOnly)
        tap("Places")

        clickableRow("SD card").assertIsDisplayed()
        clickableRow("Grant access to SD card").assertIsDisplayed()
    }
}
