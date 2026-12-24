package io.github.ctorres345.hemisphere.core.input

import android.content.Context
import android.content.res.Configuration
import android.provider.Settings
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.ctorres345.hemisphere.core.designsystem.FaceButtonLayout
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Buttons and the right stick in; keys for the focused control, Back and actions out. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class GamepadInputTest {
    private val scope = TestScope()
    private val actions = GamepadActions()
    private val input = GamepadInput(scope, actions, clock = { scope.testScheduler.currentTime })
    private val taken = mutableListOf<GamepadAction>()
    private val screen by lazy { FakeWindow(takesActions = true) }

    private class FakeWindow(
        override val takesActions: Boolean,
        view: View? = null,
    ) : GamepadWindow {
        val sent = mutableListOf<Pair<Int, Int>>()
        var backs = 0

        /** Attached, as a view outside a window always says it is in touch mode. */
        override val view: View =
            view ?: Robolectric
                .buildActivity(ComponentActivity::class.java)
                .setup()
                .get()
                .window.decorView

        override fun send(event: KeyEvent) {
            sent += event.action to event.keyCode
        }

        override fun back() {
            backs++
        }
    }

    @Before
    fun setUp() {
        touchMode(false)
        actions.add { taken.add(it) }
    }

    private fun touchMode(on: Boolean) = InstrumentationRegistry.getInstrumentation().setInTouchMode(on)

    private fun key(
        action: Int,
        keyCode: Int,
        window: GamepadWindow = screen,
        repeat: Int = 0,
    ): Boolean {
        val now = scope.testScheduler.currentTime
        return input.onKey(KeyEvent(now, now, action, keyCode, repeat), window)
    }

    private fun tap(
        keyCode: Int,
        window: GamepadWindow = screen,
    ) = key(KeyEvent.ACTION_DOWN, keyCode, window) && key(KeyEvent.ACTION_UP, keyCode, window)

    private fun pushRightStick(
        y: Float,
        action: Int = MotionEvent.ACTION_MOVE,
    ) {
        val now = scope.testScheduler.currentTime
        val coords = MotionEvent.PointerCoords().apply { setAxisValue(MotionEvent.AXIS_RZ, y) }
        val pointer = MotionEvent.PointerProperties()
        val source = InputDevice.SOURCE_JOYSTICK
        input.onMotion(
            MotionEvent.obtain(now, now, action, 1, arrayOf(pointer), arrayOf(coords), 0, 0, 1f, 1f, 1, 0, source, 0),
            screen.view,
        )
    }

    @Test
    fun aPressesTheFocusedControlAndBGoesBack() {
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertEquals(
            listOf(
                KeyEvent.ACTION_DOWN to KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.ACTION_UP to KeyEvent.KEYCODE_DPAD_CENTER,
            ),
            screen.sent,
        )

        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_B))
        assertEquals(1, screen.backs)
    }

    @Test
    fun aHeldBGoesBackOnce() {
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B)
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_B, repeat = 1)

        assertEquals(1, screen.backs)
    }

    @Test
    fun nintendoPadsSwapThem() {
        input.layout = FaceButtonLayout.Nintendo
        tap(KeyEvent.KEYCODE_BUTTON_A)
        assertEquals(1, screen.backs)
        tap(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(2, screen.sent.size)
    }

    @Test
    fun bHidesTheKeyboardBeforeItGoesBack() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keyboard = shadowOf(context.getSystemService(InputMethodManager::class.java))
        val under =
            object : View(context) {
                override fun getRootWindowInsets(): WindowInsets? =
                    WindowInsetsCompat
                        .Builder()
                        .setVisible(WindowInsetsCompat.Type.ime(), keyboard.isSoftInputVisible)
                        .build()
                        .toWindowInsets()
            }
        val dialog = FakeWindow(takesActions = false, view = under)
        context.getSystemService(InputMethodManager::class.java).showSoftInput(under, 0)
        assertTrue(keyboard.isSoftInputVisible)

        tap(KeyEvent.KEYCODE_BUTTON_B, dialog)
        assertFalse(keyboard.isSoftInputVisible)
        assertEquals(0, dialog.backs)

        tap(KeyEvent.KEYCODE_BUTTON_B, dialog)
        assertEquals(1, dialog.backs)
    }

    @Test
    @Config(sdk = [29])
    fun onAndroid10AKeyboardThatWasHiddenTakesTheB() {
        tap(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(0, screen.backs)
    }

    @Test
    @Config(sdk = [29])
    fun withARealKeyboardOneBGoesBack() {
        screen.view.resources.configuration.hardKeyboardHidden = Configuration.HARDKEYBOARDHIDDEN_NO
        tap(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals(1, screen.backs)

        Settings.Secure.putInt(screen.view.context.contentResolver, "show_ime_with_hard_keyboard", 1)
        tap(KeyEvent.KEYCODE_BUTTON_B)
        assertEquals("The on-screen one shows beside it", 1, screen.backs)
    }

    @Test
    fun aButtonHeldWhileTheLayoutChangesDoesNothing() {
        listOf(KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_Y).forEach { button ->
            input.layout = FaceButtonLayout.Xbox
            key(KeyEvent.ACTION_DOWN, button)
            input.layout = FaceButtonLayout.Nintendo
            scope.advanceTimeBy(1_000)
            key(KeyEvent.ACTION_UP, button)
        }

        assertEquals(emptyList<Pair<Int, Int>>(), screen.sent)
        assertEquals(emptyList<GamepadAction>(), taken)
        assertEquals(0, screen.backs)
    }

    @Test
    fun theOtherButtonsAreActions() {
        listOf(
            KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_Y,
            KeyEvent.KEYCODE_BUTTON_L1,
            KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_START,
            KeyEvent.KEYCODE_BUTTON_SELECT,
        ).forEach { assertTrue(tap(it)) }

        assertEquals(
            listOf(
                GamepadAction.Menu,
                GamepadAction.Mark,
                GamepadAction.PrevPane,
                GamepadAction.NextPane,
                GamepadAction.Start,
                GamepadAction.Select,
            ),
            taken,
        )
        assertTrue(screen.sent.isEmpty())
    }

    @Test
    fun aPopupKeepsTheOtherButtonsFromTheScreenBehindIt() {
        val menu = FakeWindow(takesActions = false)

        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_Y, menu))
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_L1, menu))
        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_B, menu))

        assertTrue(taken.isEmpty())
        assertEquals(1, menu.backs)
    }

    @Test
    fun theDpadIsLeftToAndroid() {
        assertFalse(tap(KeyEvent.KEYCODE_DPAD_DOWN))
        assertFalse(tap(KeyEvent.KEYCODE_DPAD_CENTER))
        assertTrue(taken.isEmpty())
    }

    @Test
    fun yHeldLongEnoughStartsARangeThatLastsUntilItIsLetGo() {
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)
        assertFalse(actions.isRangeHeld)

        scope.advanceTimeBy(500)
        assertEquals(listOf(GamepadAction.MarkRange), taken)
        assertTrue(actions.isRangeHeld)

        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_Y)
        assertFalse(actions.isRangeHeld)
        assertEquals(listOf(GamepadAction.MarkRange), taken)
    }

    @Test
    fun aDirectionWhileYIsDownStartsTheRangeAtOnce() {
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)
        assertFalse(key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))

        assertEquals(listOf(GamepadAction.MarkRange), taken)
        assertTrue(actions.isRangeHeld)
    }

    @Test
    fun aHeldRightStickGoesOnPagingUntilItIsLetGo() {
        pushRightStick(1f)
        assertEquals(listOf(GamepadAction.PageDown), taken)
        scope.advanceTimeBy(650)
        assertEquals(4, taken.size)

        pushRightStick(0f)
        scope.advanceTimeBy(1_000)
        assertEquals(4, taken.size)
    }

    @Test
    fun anotherWindowTakingTheInputLetsGoOfEverything() {
        pushRightStick(1f)
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_Y)
        taken.clear()

        input.reset()
        scope.advanceTimeBy(1_000)
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_Y)

        assertTrue(taken.isEmpty())
        assertFalse(actions.isRangeHeld)
    }

    @Test
    fun aCancelledReleaseMarksAndPressesNothing() {
        listOf(KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_A).forEach { button ->
            key(KeyEvent.ACTION_DOWN, button)
            val up = KeyEvent(0L, 0L, KeyEvent.ACTION_UP, button, 0)
            assertTrue(input.onKey(KeyEvent.changeFlags(up, KeyEvent.FLAG_CANCELED), screen))
        }

        assertEquals(emptyList<GamepadAction>(), taken)
        assertEquals(emptyList<Pair<Int, Int>>(), screen.sent)
    }

    @Test
    fun aHeldInOneWindowPressesNothingInTheNext() {
        val popup = FakeWindow(takesActions = false)
        key(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BUTTON_A)
        key(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BUTTON_A, popup)

        assertEquals(emptyList<Pair<Int, Int>>(), screen.sent + popup.sent)
    }

    @Test
    fun aCancelledStickStopsPaging() {
        pushRightStick(1f)
        pushRightStick(1f, action = MotionEvent.ACTION_CANCEL)
        taken.clear()

        scope.advanceTimeBy(1_000)

        assertEquals(emptyList<GamepadAction>(), taken)
    }

    @Test
    fun afterATouchTheFirstButtonOnlyBringsTheFocusBack() {
        touchMode(true)
        assertTrue(screen.view.isInTouchMode)

        assertTrue(tap(KeyEvent.KEYCODE_BUTTON_A))
        assertTrue(screen.sent.isEmpty())
    }

    @Test
    fun afterATouchBStillGoesBackAtOnce() {
        touchMode(true)

        tap(KeyEvent.KEYCODE_BUTTON_B)

        assertEquals(1, screen.backs)
    }

    @Test
    fun theNewestHandlerIsAskedFirst() {
        actions.add { it == GamepadAction.Menu }

        assertTrue(actions.dispatch(GamepadAction.Menu))
        assertTrue(actions.dispatch(GamepadAction.Start))

        assertEquals(listOf(GamepadAction.Start), taken)
    }
}
