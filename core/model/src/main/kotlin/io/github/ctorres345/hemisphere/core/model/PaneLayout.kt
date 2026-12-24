package io.github.ctorres345.hemisphere.core.model

/** The layout a screen shows (design-system §2): the active pane alone, or both panes side by side. */
enum class PaneLayout { Single, Dual }

/** The one rule for the layout: a pin wins, and Auto shows Dual when the window is [wideEnough]. */
fun layoutFor(
    pin: LayoutPin,
    wideEnough: Boolean,
): PaneLayout =
    when (pin) {
        LayoutPin.Single -> PaneLayout.Single
        LayoutPin.Dual -> PaneLayout.Dual
        LayoutPin.Auto -> if (wideEnough) PaneLayout.Dual else PaneLayout.Single
    }
