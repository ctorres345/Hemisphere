package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource

/**
 * A chip that is [selected] or not (prototype `.chip`). [press] is what a press does: `selectable` for one of several,
 * `toggleable` for one that is on or off by itself.
 */
@Composable
fun Chip(
    text: String,
    selected: Boolean,
    press: Modifier.() -> Modifier,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val shape = HemisphereShapes.chip
    Row(
        modifier =
            modifier
                // 36dp in layout; touch still reaches 48dp, since Compose widens a small target's hit area
                // (prototype `::after`) without moving the chips apart.
                .focusRing(shape = shape, placement = FocusRingPlacement.Outside)
                .clip(shape)
                .then(if (selected) Modifier.background(colors.accent.tint) else Modifier)
                // Always a border, the tint's own color when selected, so a chip keeps its width (prototype
                // `.chip[aria-checked=true]` turns the border transparent).
                .border(
                    BorderStroke(HemisphereSizes.border, if (selected) colors.accent.tint else colors.borderDefault),
                    shape,
                ).press()
                .heightIn(min = HemisphereSizes.settingChip)
                .padding(horizontal = HemisphereSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_chip_check),
                contentDescription = null,
                tint = colors.textPrimary,
            )
        }
        val meta = HemisphereTheme.typography.meta
        Text(
            text = text,
            style = if (selected) meta.copy(fontWeight = HemisphereTheme.typography.heading.fontWeight) else meta,
            color = if (selected) colors.textPrimary else colors.textSecondary,
        )
    }
}
