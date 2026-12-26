package io.github.ctorres345.hemisphere.feature.browser

import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing

/** The Browser's main button (prototype `.btn.primary`), with an optional [icon] before its text. */
@Composable
internal fun FilledButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    @DrawableRes icon: Int? = null,
) {
    CompactButtons {
        Button(
            onClick = onClick,
            enabled = enabled,
            shape = HemisphereShapes.row,
            contentPadding = BUTTON_PADDING,
            modifier = modifier.then(buttonModifier),
        ) {
            if (icon != null) {
                Icon(painterResource(icon), contentDescription = null, Modifier.size(HemisphereSizes.buttonIcon))
                Spacer(Modifier.width(HemisphereSpacing.s))
            }
            Text(text)
        }
    }
}

/** The Browser's plain button (prototype `.btn`). */
@Composable
internal fun OutlineButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CompactButtons {
        OutlinedButton(
            onClick = onClick,
            shape = HemisphereShapes.row,
            border = BorderStroke(HemisphereSizes.border, HemisphereTheme.colors.borderStrong),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = HemisphereTheme.colors.textPrimary),
            contentPadding = BUTTON_PADDING,
            modifier = modifier.then(buttonModifier),
        ) { Text(text) }
    }
}

/** Material would reserve 48dp around the 40dp button and the ring would float; touch reaches 48dp anyway. */
@Composable
internal fun CompactButtons(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified, content)
}

internal val buttonModifier =
    Modifier.focusRing(placement = FocusRingPlacement.Outside).heightIn(min = HemisphereSizes.button)

internal val BUTTON_PADDING = PaddingValues(horizontal = HemisphereSpacing.l)
