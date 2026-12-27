package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Dp

/**
 * Material would reserve 48dp around the 40dp button and the ring would float; touch reaches 48dp anyway. The ring
 * alone shows the focus: Material's layer over a gray button would bring its text under 4.5:1.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompactButtons(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalMinimumInteractiveComponentSize provides Dp.Unspecified,
        LocalRippleConfiguration provides FocusFillRipple,
        content = content,
    )
}
