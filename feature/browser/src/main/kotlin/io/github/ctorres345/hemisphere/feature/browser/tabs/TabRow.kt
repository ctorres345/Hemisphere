package io.github.ctorres345.hemisphere.feature.browser.tabs

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereRowHeight
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.nameOf
import io.github.ctorres345.hemisphere.feature.browser.of
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneHandle
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.places.icon

/**
 * The tabs of a pane that has more than one (prototype `.tabs`), each named by its open folder, and New tab. The one
 * shown has a button to close it. The row steps down when its pane is not the [active] one.
 */
@Composable
internal fun TabRow(
    pane: PaneState,
    volumes: List<Volume>,
    active: Boolean,
    handle: PaneHandle,
    onIntent: (PaneIntent) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(LocalInputMode.current.tabBarHeight)
                .onFocusChanged { handle.tabs.isInRow = it.hasFocus }
                .selectableGroup()
                .horizontalScroll(rememberScrollState())
                .padding(start = HemisphereSpacing.s, end = HemisphereSpacing.s, top = HemisphereSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        pane.tabs.forEachIndexed { index, tab ->
            key(tab.id) {
                val name = volumes.nameOf(tab.folder) ?: stringResource(R.string.breadcrumb_volume)
                val label = stringResource(R.string.tab_label, name, index + 1, pane.tabs.size)
                val look = TabChipLook(name, label, volumes.of(tab.folder)?.kind, index == pane.activeTab, active)
                TabChip(tab.id, look, handle, onIntent)
            }
        }
        NewTabChip(onClick = { onIntent(PaneIntent.Tab(TabIntent.New)) })
    }
}

/** What a tab's chip shows: its [name], read out as [label], and the kind of [storage] it is on, if known. */
private data class TabChipLook(
    val name: String,
    val label: String,
    val storage: Volume.Kind?,
    val selected: Boolean,
    val activePane: Boolean,
) {
    /** Only the active pane fills the chip of its tab. */
    val filled: Boolean get() = selected && activePane
}

@Composable
private fun TabChip(
    id: Int,
    look: TabChipLook,
    handle: PaneHandle,
    onIntent: (PaneIntent) -> Unit,
) {
    val colors = HemisphereTheme.colors
    val shape = HemisphereShapes.chip
    val intoView = remember { BringIntoViewRequester() }
    LaunchedEffect(look.selected) {
        if (look.selected) {
            withFrameNanos {}
            intoView.bringIntoView()
        }
    }
    Row(
        modifier =
            Modifier
                .bringIntoViewRequester(intoView)
                .height(HemisphereSizes.tabChip)
                .then(if (look.filled) Modifier.background(colors.accent.tint, shape) else Modifier)
                .border(HemisphereSizes.border, if (look.filled) colors.accent.tint else colors.borderDefault, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier =
                Modifier
                    .focusRequester(handle.tabs.chip(id))
                    .focusRing(shape = shape, placement = FocusRingPlacement.Outside)
                    .clip(shape)
                    .selectable(look.selected, role = Role.Tab) { onIntent(PaneIntent.Tab(TabIntent.Show(id))) }
                    .semantics { contentDescription = look.label }
                    .fillMaxHeight()
                    .padding(horizontal = HemisphereSpacing.m),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
        ) {
            ChipContent(look)
        }
        if (look.selected) CloseTab(look.name) { onIntent(PaneIntent.Tab(TabIntent.Close(id))) }
    }
}

@Composable
private fun ChipContent(look: TabChipLook) {
    val colors = HemisphereTheme.colors
    val color = if (look.selected) colors.textPrimary else colors.textSecondary
    if (look.storage != null) {
        Icon(
            painter = painterResource(look.storage.icon()),
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(HemisphereSizes.buttonIcon),
        )
    }
    val meta = HemisphereTheme.typography.meta.copy(textDirection = TextDirection.ContentOrLtr)
    Text(
        text = look.name,
        style = if (look.filled) meta.copy(fontWeight = HemisphereTheme.typography.heading.fontWeight) else meta,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.MiddleEllipsis,
        modifier = Modifier.widthIn(max = HemisphereSizes.tabNameMaxWidth),
    )
}

@Composable
private fun CloseTab(
    name: String,
    onClick: () -> Unit,
) {
    ChipButton(R.drawable.ic_close, stringResource(R.string.tab_close_named, name), onClick)
}

@Composable
private fun NewTabChip(onClick: () -> Unit) {
    val border = HemisphereTheme.colors.borderDefault
    ChipButton(
        icon = R.drawable.ic_new_tab,
        label = stringResource(R.string.tab_new),
        onClick = onClick,
        modifier = Modifier.border(HemisphereSizes.border, border, HemisphereShapes.chip),
        padding = HemisphereSpacing.m,
    )
}

@Composable
private fun ChipButton(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    padding: Dp = Dp.Hairline,
) {
    val shape = HemisphereShapes.chip
    Box(
        modifier =
            modifier
                .focusRing(shape = shape, placement = FocusRingPlacement.Outside)
                .clip(shape)
                .clickable(role = Role.Button, onClick = onClick)
                .height(HemisphereSizes.tabChip)
                .widthIn(min = HemisphereSizes.tabChip)
                .padding(horizontal = padding),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            tint = HemisphereTheme.colors.textSecondary,
            modifier = Modifier.size(HemisphereSizes.buttonIcon),
        )
    }
}

/** The tab row's height in this mode: lower for a gamepad, which needs no touch target. */
internal val InputMode.tabBarHeight: Dp
    get() = if (this == InputMode.Gamepad) HemisphereSizes.tabBar else HemisphereRowHeight.default
