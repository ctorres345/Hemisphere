package io.github.ctorres345.hemisphere.core.designsystem

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
        ) { ButtonContent(text, icon) }
    }
}

/**
 * A choice beside the main one: solid gray, no outline. With [danger] it loses something for good, which its label
 * says in `danger`.
 */
@Composable
fun GrayButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    @DrawableRes icon: Int? = null,
) {
    val colors = HemisphereTheme.colors
    CompactButtons {
        Button(
            onClick = onClick,
            shape = HemisphereShapes.row,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = colors.surfaceControl,
                    contentColor = if (danger) colors.danger else colors.textPrimary,
                ),
            contentPadding = BUTTON_PADDING,
            modifier = modifier.then(buttonModifier),
        ) { ButtonContent(text, icon) }
    }
}

/** A small action, or the way out of a dialog: its text only. A [quiet] one steps back beside what it belongs to. */
@Composable
fun PlainButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    quiet: Boolean = false,
) {
    val colors = HemisphereTheme.colors
    CompactButtons {
        TextButton(
            onClick = onClick,
            shape = HemisphereShapes.row,
            colors =
                ButtonDefaults.textButtonColors(
                    contentColor = if (quiet) colors.textSecondary else colors.textPrimary,
                ),
            contentPadding = PLAIN_PADDING,
            modifier = modifier.then(buttonModifier),
        ) { ButtonContent(text) }
    }
}

@Composable
private fun ButtonContent(
    text: String,
    @DrawableRes icon: Int? = null,
) {
    if (icon != null) {
        Icon(painterResource(icon), contentDescription = null, Modifier.size(HemisphereSizes.buttonIcon))
        Spacer(Modifier.width(HemisphereSpacing.s))
    }
    Text(text)
}

private val buttonModifier =
    Modifier.focusRing(placement = FocusRingPlacement.Outside).heightIn(min = HemisphereSizes.button)

private val BUTTON_PADDING = PaddingValues(horizontal = HemisphereSpacing.l)

private val PLAIN_PADDING = PaddingValues(horizontal = HemisphereSpacing.m)
