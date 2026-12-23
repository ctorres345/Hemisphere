package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp

/** The round check before a row's name while selecting (prototype `.chk`): an outline, or filled with a mark. */
@Composable
fun SelectionCheck(
    selected: Boolean,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    Box(
        modifier =
            modifier
                .size(HemisphereSizes.selectionCheck)
                .clip(CircleShape)
                .then(
                    if (selected) {
                        Modifier.background(colors.accent.fill)
                    } else {
                        Modifier.border(HemisphereSizes.selectionCheckBorder, colors.borderStrong, CircleShape)
                    },
                ),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_selection_check),
                contentDescription = null,
                tint = colors.accent.onFill,
                modifier = Modifier.size(HemisphereSizes.checkGlyph),
            )
        }
    }
}

/** Where a row's divider starts: after the check while selecting, as the prototype's `.list.selecting`. */
fun dividerStart(selecting: Boolean): Dp =
    if (selecting) HemisphereSpacing.l + HemisphereSizes.selectionCheck + HemisphereSpacing.m else HemisphereSpacing.l
