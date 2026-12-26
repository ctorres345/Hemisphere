package io.github.ctorres345.hemisphere.feature.browser.details

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.designsystem.scrollsWithDpad

/**
 * The [facts], which take the focus as one block. Up and Down scroll in [scroll] while part of the block is out of
 * view, and then leave it.
 */
@Composable
internal fun FactRows(
    facts: List<Fact>,
    scroll: ScrollState,
    modifier: Modifier = Modifier,
) {
    var height by remember { mutableIntStateOf(0) }
    val within = remember(scroll) { ScrollWithin(scroll) { height } }
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .onSizeChanged { height = it.height }
                .focusRing(placement = FocusRingPlacement.Outside)
                .scrollsWithDpad(within) { scroll.viewportSize }
                .focusable(),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        facts.forEach { FactRow(it) }
    }
}

@Composable
private fun FactRow(fact: Fact) {
    val colors = HemisphereTheme.colors
    val typography = HemisphereTheme.typography
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Text(stringResource(fact.label), style = typography.caption, color = colors.textSecondary)
        Text(fact.value, style = typography.body, color = colors.textPrimary)
        fact.note?.let { Text(it, style = typography.meta, color = colors.textSecondary) }
    }
}

/** [scroll], but down only as far as the end of a block at its start that is [height] pixels high. */
private class ScrollWithin(
    private val scroll: ScrollState,
    private val height: () -> Int,
) : ScrollableState by scroll {
    override val canScrollForward: Boolean
        get() = scroll.canScrollForward && scroll.value + scroll.viewportSize < height()

    override val canScrollBackward: Boolean get() = scroll.canScrollBackward
}
