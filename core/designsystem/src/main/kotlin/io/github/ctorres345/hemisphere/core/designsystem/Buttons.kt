package io.github.ctorres345.hemisphere.core.designsystem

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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource

/** A screen's main button (prototype `.btn.primary`), with an optional [icon] before its text. */
@Composable
fun FilledButton(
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

/** A plain button (prototype `.btn`). */
@Composable
fun OutlineButton(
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

private val buttonModifier =
    Modifier.focusRing(placement = FocusRingPlacement.Outside).heightIn(min = HemisphereSizes.button)

private val BUTTON_PADDING = PaddingValues(horizontal = HemisphereSpacing.l)
