package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.github.ctorres345.hemisphere.core.designsystem.CompactButtons
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing

/** An outlined text button (prototype `.btn`), or a filled one for the choice to prefer (`.btn.primary`). */
@Composable
internal fun SheetButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    look: ButtonLook = ButtonLook.Plain,
) {
    val colors = HemisphereTheme.colors
    val content =
        when (look) {
            ButtonLook.Plain -> colors.textPrimary
            ButtonLook.Primary -> colors.accent.onFill
            ButtonLook.Danger -> colors.danger
        }
    val border = if (look == ButtonLook.Primary) colors.accent.fill else colors.borderStrong
    CompactButtons {
        OutlinedButton(
            onClick = onClick,
            shape = HemisphereShapes.row,
            border = BorderStroke(HemisphereSizes.border, border),
            colors =
                if (look == ButtonLook.Primary) {
                    ButtonDefaults.outlinedButtonColors(containerColor = colors.accent.fill, contentColor = content)
                } else {
                    ButtonDefaults.outlinedButtonColors(contentColor = content)
                },
            contentPadding = PaddingValues(horizontal = HemisphereSpacing.l),
            modifier =
                modifier
                    .focusRing(placement = FocusRingPlacement.Outside)
                    .heightIn(min = HemisphereSizes.button),
        ) { Text(text) }
    }
}
