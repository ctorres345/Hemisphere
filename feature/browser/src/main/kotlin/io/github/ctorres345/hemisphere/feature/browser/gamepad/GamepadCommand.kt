package io.github.ctorres345.hemisphere.feature.browser.gamepad

import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent

/** What a gamepad button does in the Browser. */
internal sealed interface GamepadCommand {
    /** Something the ViewModel does. */
    data class Send(
        val intent: BrowserIntent,
    ) : GamepadCommand

    /** Opens the focused row's menu. */
    data object OpenRowMenu : GamepadCommand

    /** Moves the active pane's list, and the focus in it, by a page. */
    data class Page(
        val down: Boolean,
    ) : GamepadCommand
}
