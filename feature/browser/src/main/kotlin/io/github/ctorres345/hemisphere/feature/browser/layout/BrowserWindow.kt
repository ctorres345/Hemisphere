package io.github.ctorres345.hemisphere.feature.browser.layout

import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.model.Orientation

/** The window the Browser is shown in, as the screen measures it. */
data class BrowserWindow(
    val width: Dp,
    val orientation: Orientation,
) {
    /** Whether Auto shows Dual here. */
    val wideEnough: Boolean get() = width >= HemisphereSizes.dualMinWidth
}
