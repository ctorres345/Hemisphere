package io.github.ctorres345.hemisphere.core.input

import android.app.Dialog
import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.activity.findViewTreeOnBackPressedDispatcherOwner
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import io.github.ctorres345.hemisphere.core.designsystem.FaceButtonLayout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Android's "Show on-screen keyboard" setting for when a real one is attached. */
private const val SHOWS_BESIDE_REAL_KEYBOARD = "show_ime_with_hard_keyboard"

/** The window a gamepad button reached: the Activity's, or a popup's (a menu, a dialog, a sheet). */
interface GamepadWindow {
    /** Any view of the window. */
    val view: View

    /** Whether the screens' handlers get the buttons. False in a popup, which covers them. */
    val takesActions: Boolean

    /** Sends [event] to the window as if Android had. */
    fun send(event: KeyEvent)

    /** What system Back does in this window. */
    fun back()

    /** Hides the on-screen keyboard over this window, as system Back does first. False when none shows. */
    fun hideKeyboard(): Boolean {
        val mayShow =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ViewCompat.getRootWindowInsets(view)?.isVisible(WindowInsetsCompat.Type.ime()) == true
            } else {
                // Before Android 11 a dialog's insets leave the keyboard out, but hiding it says whether it showed.
                // It says so too when a real keyboard kept it away.
                view.resources.configuration.hardKeyboardHidden != Configuration.HARDKEYBOARDHIDDEN_NO ||
                    Settings.Secure.getInt(view.context.contentResolver, SHOWS_BESIDE_REAL_KEYBOARD, 0) == 1
            }
        val keyboard = view.context.getSystemService(InputMethodManager::class.java)
        return mayShow && keyboard.hideSoftInputFromWindow(view.windowToken, 0)
    }
}

/**
 * Turns the gamepad's buttons and right stick into what they do (docs/design-system.md §3). Ⓐ becomes the
 * D-pad's center key and Ⓑ system Back, so every control and dialog works with them in both face-button
 * layouts; the other buttons go to [actions]. The D-pad and the left stick are left to Android, which moves
 * the focus with them.
 *
 * Android's own fallbacks for these buttons (Ⓨ is the space bar, Start presses the focused control) never
 * run, as [onKey] takes every button that has an action.
 */
class GamepadInput(
    private val scope: CoroutineScope,
    private val actions: GamepadActions,
    private val clock: () -> Long = SystemClock::uptimeMillis,
) {
    private val mapper = GamepadMapper()

    init {
        actions.rangeHeld = { mapper.isRangeHeld }
    }

    /** Which labels the pad's face buttons carry. A change lets go of what is held: it now means something else. */
    var layout: FaceButtonLayout
        get() = mapper.layout
        set(value) {
            if (value == mapper.layout) return
            mapper.layout = value
            reset()
        }

    private var ticking: Job? = null

    /** The key whose press only brought the focus back; its repeats and its release do nothing either. */
    private var swallowed: Int? = null

    /** The window that Ⓐ is held down in. */
    private var confirming: View? = null

    /** A key reached [window]. True when it was a gamepad button and is done with. */
    fun onKey(
        event: KeyEvent,
        window: GamepadWindow,
    ): Boolean {
        // Android cancels the held keys of a window that loses the input: their release is no press.
        if (event.isCanceled) mapper.reset()
        val action = mapper.actionFor(event.keyCode)
        if (action == null || !KeyEvent.isGamepadButton(event.keyCode)) {
            // A direction: Android moves the focus with it, after a held Ⓨ marked the row it leaves.
            if (window.takesActions) dispatch(mapper.onKey(event.toGamepadKeyEvent()))
            return false
        }
        if (!isSwallowed(event, action, window.view)) onButton(event, action, window)
        return true
    }

    private fun onButton(
        event: KeyEvent,
        action: GamepadAction,
        window: GamepadWindow,
    ) {
        when (action) {
            GamepadAction.Confirm -> onConfirm(event, window)
            GamepadAction.Back -> if (event.isFirstDown && !window.hideKeyboard()) window.back()
            else -> if (window.takesActions) dispatch(mapper.onKey(event.toGamepadKeyEvent()))
        }
    }

    /**
     * Presses the focused control when the button is let go in the window it went down in. Not before: Compose
     * cannot take a key press back, so a press that Android cancels would still click, or count as a long one.
     */
    private fun onConfirm(
        event: KeyEvent,
        window: GamepadWindow,
    ) {
        val root = window.view.rootView
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (event.isFirstDown) confirming = root
            return
        }
        if (confirming === root && !event.isCanceled) {
            window.send(event.toCenterKey(KeyEvent.ACTION_DOWN))
            window.send(event.toCenterKey(KeyEvent.ACTION_UP))
        }
        confirming = null
    }

    /** A joystick event reached the Activity's window, which holds [view]. Android still gets it, for the D-pad. */
    fun onMotion(
        event: MotionEvent,
        view: View,
    ) {
        if (isPointerSource(event.source) || !isGamepadSource(event.source)) return
        if (event.actionMasked == MotionEvent.ACTION_CANCEL) return mapper.reset()
        val found = mapper.onMotion(event.toGamepadMotionEvent())
        if (found.any { it in GamepadMapper.PAGES }) view.leaveTouchMode()
        dispatch(found)
    }

    /** Lets go of everything held: another window gets the releases now, or the pad is gone. */
    fun reset() {
        mapper.reset()
        swallowed = null
        confirming = null
    }

    /**
     * After a touch nothing has the focus. The first button then only brings it back when it would act on the
     * focused control; the others do their work at once.
     */
    private fun isSwallowed(
        event: KeyEvent,
        action: GamepadAction,
        view: View,
    ): Boolean {
        if (event.isFirstDown) {
            swallowed = null
            if (view.leaveTouchMode() && action in NEEDS_FOCUS) swallowed = event.keyCode
        }
        return event.keyCode == swallowed
    }

    private fun dispatch(found: List<GamepadAction>) {
        found.filterNot { it in LEFT_TO_ANDROID }.forEach(actions::dispatch)
        if (!mapper.needsTicks || ticking?.isActive == true) return
        ticking =
            scope.launch {
                while (mapper.needsTicks) {
                    delay(TICK_MS)
                    mapper.tick(clock()).filterNot { it in LEFT_TO_ANDROID }.forEach(actions::dispatch)
                }
            }
    }

    private companion object {
        const val TICK_MS = 25L
        val NEEDS_FOCUS = setOf(GamepadAction.Confirm, GamepadAction.Menu, GamepadAction.Mark)

        /** The D-pad and stick move the focus as key events, and its center key presses it. */
        val LEFT_TO_ANDROID =
            setOf(
                GamepadAction.Up,
                GamepadAction.Down,
                GamepadAction.Left,
                GamepadAction.Right,
                GamepadAction.Confirm,
            )
    }
}

/** The popup window that holds [view]. */
class PopupWindow(
    override val view: View,
) : GamepadWindow {
    override val takesActions = false

    override fun send(event: KeyEvent) {
        view.rootView.dispatchKeyEvent(event)
    }

    /** A dialog has a back dispatcher of its own; a menu closes on the Back key. */
    override fun back() {
        // From a menu the search can go on into the Activity, whose Back would act behind the menu.
        val dialog = view.findViewTreeOnBackPressedDispatcherOwner().takeIf { it is Dialog }
        if (dialog != null) {
            dialog.onBackPressedDispatcher.onBackPressed()
        } else {
            val now = SystemClock.uptimeMillis()
            listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { action ->
                view.rootView.dispatchKeyEvent(KeyEvent(now, now, action, KeyEvent.KEYCODE_BACK, 0))
            }
        }
    }
}

private val KeyEvent.isFirstDown: Boolean get() = action == KeyEvent.ACTION_DOWN && repeatCount == 0

private fun KeyEvent.toCenterKey(action: Int) =
    KeyEvent(downTime, eventTime, action, KeyEvent.KEYCODE_DPAD_CENTER, 0, metaState, deviceId, scanCode, flags, source)

/** Leaves touch mode, which gives something the focus. False when the window was not in it. */
private fun View.leaveTouchMode(): Boolean {
    if (!isInTouchMode) return false
    rootView.requestFocusFromTouch()
    return true
}
