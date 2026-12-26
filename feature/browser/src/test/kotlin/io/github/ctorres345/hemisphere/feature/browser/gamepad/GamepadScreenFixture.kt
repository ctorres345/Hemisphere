package io.github.ctorres345.hemisphere.feature.browser.gamepad

import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.input.InputMode.Companion.Keyboard
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputReporter
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.input.LocalGamepadActions
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.receive.ReceiveFiles
import io.github.ctorres345.hemisphere.feature.browser.receive.SentFiles
import io.github.ctorres345.hemisphere.feature.browser.selection.keyOf
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule

/** The Browser with a gamepad: real buttons in, over the real ViewModel and a folder in memory. */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
abstract class GamepadScreenFixture : BrowserViewModelFixture() {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val pad = TestPad { compose.activity }
    private lateinit var view: View
    protected var mode by mutableStateOf(InputMode.Gamepad)
    protected lateinit var viewModel: BrowserViewModel

    /** What the app was sent. */
    protected var arriving by mutableStateOf<SentFiles?>(null)

    @Before
    fun fillHome() {
        provider.addFolder(home, folder("Music"), *files("a.txt", "b.txt", "c.txt"))
        provider.addFolder(music, file("song.mp3", size = 1))
    }

    protected fun show() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(false)
        viewModel = viewModel()
        compose.setContent {
            view = LocalView.current
            CompositionLocalProvider(
                LocalInputMode provides mode,
                LocalGamepadActions provides pad.actions,
                LocalInputReporter provides pad.reporter,
            ) {
                val modes = LocalInputModeManager.current
                LaunchedEffect(modes) { modes.requestInputMode(Keyboard) }
                HemisphereTheme {
                    val state by viewModel.state.collectAsState()
                    ReceiveFiles(state.received, arriving, viewModel::onIntent)
                    BrowserScreen(state = state, onIntent = viewModel::onIntent)
                }
            }
        }
        compose.waitForIdle()
    }

    protected fun press(keyCode: Int) {
        compose.runOnUiThread {
            pad.down(keyCode)
            pad.up(keyCode)
        }
        settle()
    }

    /** Lets the screen settle, and does what Android does when the focused view loses its focus. */
    protected fun settle() {
        compose.waitForIdle()
        compose.runOnIdle { if (!view.hasFocus()) view.requestFocus(View.FOCUS_DOWN) }
        compose.waitForIdle()
    }

    protected fun hold(keyCode: Int) = compose.runOnUiThread { pad.down(keyCode) }

    protected fun letGo(keyCode: Int) = compose.runOnUiThread { pad.up(keyCode) }

    /** What Android does with a held button when a menu, a dialog or another app takes the input. */
    protected fun takeInputAway(keyCode: Int) = compose.runOnUiThread { pad.cancel(keyCode) }

    /** What a touch on nothing does: the window is in touch mode, where rows have no focus. */
    protected fun touch() {
        InstrumentationRegistry.getInstrumentation().setInTouchMode(true)
        compose.waitForIdle()
    }

    protected fun page(down: Boolean) {
        compose.runOnUiThread { pad.page(down) }
        settle()
    }

    protected fun files(vararg names: String) = names.map { file(it, size = 1) }.toTypedArray()

    /** Changes the open folder behind the app's back, and lets the app read it again. */
    protected fun outsideTheApp(change: suspend () -> Unit) {
        runBlocking { change() }
        main.dispatcher.scheduler.advanceTimeBy(REFRESHED_AFTER_MS)
        settle()
    }

    /** A button pressed while a menu or dialog is open: its window gets it. */
    protected fun pressInPopup(key: Key) {
        compose.onAllNodes(isRoot()).onLast().performKeyInput { pressKey(key) }
        settle()
    }

    protected fun row(
        name: String,
        pane: PaneId = PaneId.Left,
    ) = compose.onAllNodesWithText(name).let { if (dual) it[pane.ordinal] else it[0] }

    protected val dual get() = viewModel.state.value.shell.layout == PaneLayout.Dual

    protected fun selectedNames(pane: PaneId = PaneId.Left) =
        viewModel.state.value.panes
            .getValue(pane)
            .tab
            .run { listing.entries.filter { keyOf(it) in selection }.map { it.name } }

    protected fun focusedName(): String {
        val names =
            viewModel.tab.listing.entries
                .map { it.name }
        return names.single { name ->
            compose
                .onAllNodes(hasText(name) and hasClickAction())
                .fetchSemanticsNodes()
                .any { it.config.getOrNull(SemanticsProperties.Focused) == true }
        }
    }

    private companion object {
        const val REFRESHED_AFTER_MS = 1_000L
    }

    protected fun paneCalled(pane: PaneId) =
        SemanticsMatcher("is the ${pane.name} pane") {
            it.config.getOrElseNullable(SemanticsProperties.PaneTitle) { null }?.startsWith(pane.name) == true
        }
}
