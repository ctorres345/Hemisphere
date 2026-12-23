package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.reportsInput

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
        modifier = Modifier.reportsInput(),
        content = content,
    )
}
