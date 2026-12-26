package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.Dp

/** Material would reserve 48dp around the 40dp button and the ring would float; touch reaches 48dp anyway. */
@Composable
fun CompactButtons(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified, content)
}
