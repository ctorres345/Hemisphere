package io.github.ctorres345.hemisphere.feature.browser.breadcrumbs

import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager

/**
 * The system's input mode after a key or gamepad press. Robolectric stays in touch mode, where Android
 * gives buttons no focus. Provide it as `LocalInputModeManager`.
 */
internal object KeyboardMode : InputModeManager {
    override val inputMode = InputMode.Keyboard

    override fun requestInputMode(inputMode: InputMode) = inputMode == InputMode.Keyboard
}
