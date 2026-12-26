package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role

/** A checkbox with its [text]. The whole row toggles it (prototype `.ckrow`). */
@Composable
fun CheckRow(
    text: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val box = if (checked) colors.accent.fill else colors.borderStrong
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .focusRing()
                .clip(HemisphereShapes.row)
                .toggleable(value = checked, role = Role.Checkbox, onValueChange = onChange)
                .heightIn(min = HemisphereRowHeight.default)
                .padding(horizontal = HemisphereSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        Box(
            modifier =
                Modifier
                    .size(HemisphereSizes.checkbox)
                    .clip(HemisphereShapes.chip)
                    .then(if (checked) Modifier.background(box) else Modifier)
                    .border(HemisphereSizes.selectionCheckBorder, box, HemisphereShapes.chip),
            contentAlignment = Alignment.Center,
        ) {
            if (checked) {
                Icon(
                    painter = painterResource(R.drawable.ic_check_row),
                    contentDescription = null,
                    tint = colors.accent.onFill,
                    modifier = Modifier.size(HemisphereSizes.checkGlyph),
                )
            }
        }
        Text(
            text = text,
            style = HemisphereTheme.typography.body,
            color = colors.textPrimary,
        )
    }
}
