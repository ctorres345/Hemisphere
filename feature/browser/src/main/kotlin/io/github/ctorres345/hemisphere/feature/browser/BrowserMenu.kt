package io.github.ctorres345.hemisphere.feature.browser

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.MenuItemColors
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.designsystem.reportsInput
import io.github.ctorres345.hemisphere.core.model.FsPath

/** The Browser's menu surface (prototype `.menu`): the overlay surface, the sheet radius and a hairline border. */
@Composable
internal fun BrowserMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss,
        shape = HemisphereShapes.sheet,
        containerColor = HemisphereTheme.colors.surfaceOverlay,
        border = BorderStroke(HemisphereSizes.border, HemisphereTheme.colors.borderDefault),
        // The menu is its own window: report its input, so a tap in it hides the focus ring.
        modifier = Modifier.widthIn(min = HemisphereSizes.menuMinWidth).reportsInput(),
        content = content,
    )
}

/** Whether [folder]'s menu is open. Another folder starts with it closed, as when a pulled card moves the pane home. */
@Composable
internal fun rememberMenuOpen(folder: FsPath): MutableState<Boolean> = remember(folder) { mutableStateOf(false) }

/** One item of a [BrowserMenu] with a check at its end while [checked]. It is off until that is known: not null. */
@Composable
internal fun CheckMenuItem(
    @StringRes label: Int,
    checked: Boolean?,
    modifier: Modifier = Modifier,
    @DrawableRes icon: Int? = null,
    onClick: () -> Unit,
) {
    val colors = HemisphereTheme.colors
    DropdownMenuItem(
        text = { Text(stringResource(label), style = HemisphereTheme.typography.body) },
        leadingIcon = icon?.let { { Icon(painter = painterResource(it), contentDescription = null) } },
        trailingIcon = {
            if (checked == true) {
                Icon(
                    painter = painterResource(R.drawable.ic_check),
                    contentDescription = null,
                    modifier = Modifier.size(HemisphereSizes.buttonIcon),
                )
            }
        },
        onClick = onClick,
        enabled = checked != null,
        colors =
            MenuDefaults.itemColors(
                textColor = colors.textPrimary,
                leadingIconColor = colors.textSecondary,
                trailingIconColor = colors.accent.text,
            ),
        modifier = modifier.focusRing(fill = true),
    )
}

/** One item of a [BrowserMenu]. */
@Composable
internal fun MenuItem(
    @StringRes label: Int,
    @DrawableRes icon: Int,
    colors: MenuItemColors = MenuDefaults.itemColors(leadingIconColor = HemisphereTheme.colors.textSecondary),
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(stringResource(label), style = HemisphereTheme.typography.body) },
        leadingIcon = { Icon(painter = painterResource(icon), contentDescription = null) },
        onClick = onClick,
        colors = colors,
        modifier = Modifier.focusRing(fill = true),
    )
}
