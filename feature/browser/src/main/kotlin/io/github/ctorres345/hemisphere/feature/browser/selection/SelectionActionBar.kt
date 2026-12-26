package io.github.ctorres345.hemisphere.feature.browser.selection

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.rememberMenuOpen

/** The phone's action bar at the bottom while selecting (prototype `.actbar`): icon over label. */
@Composable
internal fun SelectionActionBar(
    summary: SelectionSummary,
    from: FsPath,
    onIntent: (PaneIntent) -> Unit,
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
            modifier =
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = HemisphereSpacing.xs),
            horizontalArrangement = Arrangement.SpaceAround,
        ) {
            listOf(SelectionAction.Copy, SelectionAction.Move, SelectionAction.Rename).forEach { action ->
                BarAction(action, summary.allows(action), from, onIntent)
            }
            BarMore(summary, from, onIntent)
            BarAction(SelectionAction.Delete, summary.allows(SelectionAction.Delete), from, onIntent)
        }
    }
}

@Composable
private fun BarAction(
    action: SelectionAction,
    enabled: Boolean,
    from: FsPath,
    onIntent: (PaneIntent) -> Unit,
) {
    val colors =
        ButtonDefaults.textButtonColors(
            contentColor = action.color(enabled = true),
            disabledContentColor = action.color(enabled = false),
        )
    BarButton(action.label(), action.icon(), colors, enabled) { onIntent(PaneIntent.Act(action, from)) }
}

@Composable
private fun BarMore(
    summary: SelectionSummary,
    from: FsPath,
    onIntent: (PaneIntent) -> Unit,
) {
    var open by rememberMenuOpen(from)
    Box {
        val colors = ButtonDefaults.textButtonColors(contentColor = HemisphereTheme.colors.textPrimary)
        BarButton(R.string.action_more, R.drawable.ic_more, colors) { open = true }
        SelectionMenu(
            expanded = open,
            onDismiss = { open = false },
            actions = listOf(SelectionAction.Extract, SelectionAction.DeleteForever).filter(summary::allows),
            onAction = { onIntent(PaneIntent.Act(it, from)) },
        )
    }
}

@Composable
private fun BarButton(
    @StringRes label: Int,
    @DrawableRes icon: Int,
    colors: ButtonColors,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        enabled = enabled,
        shape = HemisphereShapes.row,
        colors = colors,
        contentPadding = PaddingValues(horizontal = HemisphereSpacing.s, vertical = HemisphereSpacing.xs),
        modifier =
            Modifier
                .widthIn(min = HemisphereSizes.actionMinWidth)
                .focusRing(),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(painter = painterResource(icon), contentDescription = null)
            Text(text = stringResource(label), style = HemisphereTheme.typography.caption)
        }
    }
}
