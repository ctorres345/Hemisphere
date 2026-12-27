package io.github.ctorres345.hemisphere.feature.browser.clipboard

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import io.github.ctorres345.hemisphere.core.designsystem.FilledButton
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.feature.browser.R

/** What the tray says. [name] is what TalkBack calls the tray, and [closeLabel] its cross. */
internal class TrayText(
    val name: String,
    @param:DrawableRes val icon: Int,
    val title: String,
    val details: String?,
    val closeLabel: String,
)

/** The tray's button. */
internal class TrayAction(
    val label: String,
    @param:DrawableRes val icon: Int,
    val onClick: () -> Unit,
)

/**
 * The bar for what waits to be put in a folder (prototype `.tray`): what it is, the [action] that puts it in the
 * open folder, and a cross that drops it.
 */
@Composable
internal fun Tray(
    text: TrayText,
    action: TrayAction?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    Surface(
        modifier =
            modifier
                .fillMaxWidth()
                .windowInsetsPadding(
                    WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom),
                ).padding(start = HemisphereSpacing.s, end = HemisphereSpacing.s, bottom = HemisphereSpacing.s)
                .semantics {
                    isTraversalGroup = true
                    paneTitle = text.name
                },
        shape = HemisphereShapes.sheet,
        color = colors.surfaceOverlay,
        contentColor = colors.textPrimary,
        border = BorderStroke(HemisphereSizes.border, colors.borderDefault),
    ) {
        Row(
            modifier =
                Modifier
                    .heightIn(min = HemisphereSizes.clipboardTray)
                    .padding(start = HemisphereSpacing.m, end = HemisphereSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
        ) {
            Icon(painterResource(text.icon), contentDescription = null, tint = colors.textSecondary)
            TrayLines(text.title, text.details, Modifier.weight(1f))
            if (action != null) FilledButton(action.label, action.onClick, icon = action.icon)
            IconButton(onClick = onClose, modifier = Modifier.focusRing()) {
                Icon(
                    painter = painterResource(R.drawable.ic_close),
                    contentDescription = text.closeLabel,
                    tint = colors.textSecondary,
                )
            }
        }
    }
}

@Composable
private fun TrayLines(
    title: String,
    details: String?,
    modifier: Modifier = Modifier,
) {
    Column(modifier.semantics(mergeDescendants = true) {}) {
        Text(
            text = title,
            style = HemisphereTheme.typography.body,
            fontWeight = HemisphereTheme.typography.heading.fontWeight,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (details != null) {
            Text(
                text = details,
                style = HemisphereTheme.typography.meta,
                color = HemisphereTheme.colors.textSecondary,
                maxLines = 1,
                // A size can stand at either end.
                overflow = TextOverflow.MiddleEllipsis,
            )
        }
    }
}
