package io.github.ctorres345.hemisphere.feature.trash

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing

private enum class SelectionAction(
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
    val intent: TrashIntent,
    val danger: Boolean = false,
) {
    Restore(R.string.trash_restore, R.drawable.ic_restore, TrashIntent.Restore),
    DeleteForever(R.string.trash_delete_forever, R.drawable.ic_delete, TrashIntent.DeleteForever, danger = true),
}

private fun TrashUiState.allows(action: SelectionAction): Boolean = action != SelectionAction.Restore || canRestore

@Composable
private fun actionColor(
    enabled: Boolean,
    danger: Boolean,
) = when {
    !enabled -> HemisphereTheme.colors.textTertiary
    danger -> HemisphereTheme.colors.danger
    else -> HemisphereTheme.colors.textPrimary
}

/**
 * How the top bar looks: the lower bar of [dual], and whether it holds the selection's actions. It does not with
 * Dual pinned on a narrow screen, where they do not fit beside the count.
 */
internal data class TopBarLayout(
    val dual: Boolean,
    val holdsActions: Boolean,
)

/**
 * Back, the title and Empty Trash; while selecting, Leave selection, the count, the size, Select all and, where the
 * [layout] has room for them, the actions. The first button is one and the same, so a gamepad's focus stays
 * on it when it changes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrashTopBar(
    state: TrashUiState,
    layout: TopBarLayout,
    onIntent: (TrashIntent) -> Unit,
    onBack: () -> Unit,
    back: FocusRequester,
) {
    val colors = HemisphereTheme.colors
    val selecting = state.selecting
    Column {
        TopAppBar(
            title = { if (selecting) SelectionTitle(state, layout.dual) else ScreenTitle(layout.dual) },
            navigationIcon = {
                BarIcon(
                    icon = if (selecting) R.drawable.ic_close else R.drawable.ic_back,
                    label = if (selecting) R.string.trash_leave_selection else R.string.trash_back,
                    onClick = { if (selecting) onIntent(TrashIntent.ClearSelection) else onBack() },
                    modifier = Modifier.focusRequester(back),
                )
            },
            actions = {
                if (selecting) {
                    SelectionSize(state.selectedItems.summary())
                    BarIcon(R.drawable.ic_select_all, R.string.trash_select_all, { onIntent(TrashIntent.SelectAll) })
                    if (layout.holdsActions) {
                        SelectionAction.entries.forEach { action ->
                            val enabled = state.allows(action)
                            LabeledBarButton(action.icon, action.label, action.danger, enabled) {
                                onIntent(action.intent)
                            }
                        }
                    }
                } else if (state.items.isNotEmpty()) {
                    LabeledBarButton(R.drawable.ic_delete, R.string.trash_empty, danger = true) {
                        onIntent(TrashIntent.EmptyTrash)
                    }
                }
            },
            expandedHeight = if (layout.dual) HemisphereSizes.topBar else HemisphereSizes.appBar,
            windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top),
            colors =
                if (selecting) {
                    TopAppBarDefaults.topAppBarColors(
                        containerColor = colors.accent.tint,
                        titleContentColor = colors.textPrimary,
                    )
                } else {
                    TopAppBarDefaults.topAppBarColors()
                },
        )
        if (layout.dual) HorizontalDivider(thickness = HemisphereSizes.border, color = colors.borderDefault)
    }
}

@Composable
private fun ScreenTitle(dual: Boolean) {
    Text(
        text = stringResource(R.string.trash_title),
        style = if (dual) HemisphereTheme.typography.heading else LocalTextStyle.current,
    )
}

@Composable
private fun SelectionTitle(
    state: TrashUiState,
    dual: Boolean,
) {
    Column {
        Text(
            text = selectionTitle(state.selectedItems.summary()),
            style = HemisphereTheme.typography.heading.merge(EQUAL_WIDTH_DIGITS),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        if (!dual) {
            Text(
                text = stringResource(R.string.trash_title),
                style = HemisphereTheme.typography.meta,
                color = HemisphereTheme.colors.textSecondary,
            )
        }
    }
}

/** How big the selection is, on its own at the end of the bar. Nothing while a size is not known. */
@Composable
private fun SelectionSize(summary: TrashSummary) {
    if (!summary.complete) return
    Text(
        text = sizeText(summary.bytes),
        style = HemisphereTheme.typography.body.merge(EQUAL_WIDTH_DIGITS),
        color = HemisphereTheme.colors.textPrimary,
        maxLines = 1,
    )
}

private val EQUAL_WIDTH_DIGITS = TextStyle(fontFeatureSettings = "tnum")

private fun Modifier.focusRingWithinTopBar() = focusRing().sizeIn(maxHeight = HemisphereSizes.topBar)

@Composable
private fun BarIcon(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    IconButton(onClick = onClick, modifier = modifier.focusRingWithinTopBar()) {
        Icon(painterResource(icon), stringResource(label), tint = HemisphereTheme.colors.textSecondary)
    }
}

@Composable
private fun LabeledBarButton(
    @DrawableRes icon: Int,
    @StringRes label: Int,
    danger: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val color = actionColor(enabled, danger)
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = HemisphereShapes.row,
        contentPadding = PaddingValues(horizontal = HemisphereSpacing.m),
        modifier = Modifier.focusRingWithinTopBar(),
    ) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(HemisphereSizes.buttonIcon), tint = color)
        Spacer(Modifier.width(HemisphereSpacing.s))
        Text(stringResource(label), color = color, maxLines = 1)
    }
}

/** The action bar at the bottom while selecting (prototype `.actbar`): icon over label. */
@Composable
internal fun TrashActionBar(
    state: TrashUiState,
    onIntent: (TrashIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    Column(
        modifier
            .fillMaxWidth()
            .background(colors.surfaceRaised)
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
            ),
    ) {
        HorizontalDivider(thickness = HemisphereSizes.border, color = colors.borderDefault)
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = HemisphereSpacing.xs),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            SelectionAction.entries.forEach { action ->
                val enabled = state.allows(action)
                val color = actionColor(enabled, action.danger)
                TextButton(
                    onClick = { onIntent(action.intent) },
                    enabled = enabled,
                    shape = HemisphereShapes.row,
                    contentPadding =
                        PaddingValues(horizontal = HemisphereSpacing.s, vertical = HemisphereSpacing.xs),
                    modifier = Modifier.widthIn(min = HemisphereSizes.actionMinWidth).focusRing(),
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(painterResource(action.icon), contentDescription = null, tint = color)
                        Text(stringResource(action.label), style = HemisphereTheme.typography.caption, color = color)
                    }
                }
            }
        }
    }
}
