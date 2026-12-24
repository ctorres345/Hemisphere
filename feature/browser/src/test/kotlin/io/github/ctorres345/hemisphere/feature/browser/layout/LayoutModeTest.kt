package io.github.ctorres345.hemisphere.feature.browser.layout

import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.PaneLayout
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.layoutFor
import org.junit.Assert.assertEquals
import org.junit.Test

/** Auto picks by width at the 600dp threshold; a pin always wins. */
class LayoutModeTest {
    private fun window(width: Float) = BrowserWindow(Dp(width), Orientation.Landscape)

    @Test
    fun `Auto shows Dual from 600dp and Single below it`() {
        assertEquals(PaneLayout.Dual, layoutFor(LayoutPin.Auto, window(600f).wideEnough))
        assertEquals(PaneLayout.Single, layoutFor(LayoutPin.Auto, window(599f).wideEnough))
    }

    @Test
    fun `a pin wins over the width`() {
        assertEquals(PaneLayout.Single, layoutFor(LayoutPin.Single, window(960f).wideEnough))
        assertEquals(PaneLayout.Dual, layoutFor(LayoutPin.Dual, window(411f).wideEnough))
    }

    @Test
    fun `each orientation has its own pin`() {
        val settings = Settings(layoutPinPortrait = LayoutPin.Dual, layoutPinLandscape = LayoutPin.Single)

        assertEquals(LayoutPin.Dual, settings.pinFor(Orientation.Portrait))
        assertEquals(LayoutPin.Single, settings.pinFor(Orientation.Landscape))
    }
}
