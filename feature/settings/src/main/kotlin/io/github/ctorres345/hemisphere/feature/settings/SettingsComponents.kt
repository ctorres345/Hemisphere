package io.github.ctorres345.hemisphere.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.Accent

/**
 * One choice of several, saved on press: segments of the same width in one track. Labels that do not fit in one line
 * (a narrow window, large text) make two columns, then one.
 */
@Composable
internal fun <T> SegmentedChoice(
    choices: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onChoose: (T) -> Unit,
    selectedFocus: FocusRequester? = null,
) {
    Layout(
        content = {
            choices.forEach { choice ->
                val isSelected = choice == selected
                Segment(
                    text = label(choice),
                    selected = isSelected,
                    onClick = { onChoose(choice) },
                    modifier =
                        if (isSelected && selectedFocus != null) Modifier.focusRequester(selectedFocus) else Modifier,
                )
            }
        },
        modifier =
            Modifier
                .padding(start = HemisphereSpacing.l, end = HemisphereSpacing.l, bottom = HemisphereSpacing.s)
                .widthIn(max = HemisphereSizes.sheetWidth)
                .fillMaxWidth()
                .background(HemisphereTheme.colors.surfaceRaised, HemisphereShapes.row)
                .padding(HemisphereSpacing.xs)
                .selectableGroup(),
    ) { measurables, constraints ->
        val gap = HemisphereSpacing.xs.roundToPx()
        val widest = measurables.maxOf { it.maxIntrinsicWidth(Constraints.Infinity) }
        val columns = columnsFor(measurables.size, widest, gap, constraints.maxWidth)
        val width = (constraints.maxWidth - gap * (columns - 1)) / columns
        val height = measurables.maxOf { it.minIntrinsicHeight(width) }
        val placeables = measurables.map { it.measure(Constraints.fixed(width, height)) }
        val rows = (placeables.size + columns - 1) / columns
        layout(constraints.maxWidth, rows * height + gap * (rows - 1)) {
            placeables.forEachIndexed { index, placeable ->
                placeable.placeRelative((index % columns) * (width + gap), (index / columns) * (height + gap))
            }
        }
    }
}

/** All [count] side by side when the [widest] fits in its share of [width], else two columns, else one. */
internal fun columnsFor(
    count: Int,
    widest: Int,
    gap: Int,
    width: Int,
): Int = listOf(count, 2).firstOrNull { widest * it + gap * (it - 1) <= width } ?: 1

/** The selected one has a line and heavier text as well as its color. */
@Composable
private fun Segment(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val shape = HemisphereShapes.tile
    val body = HemisphereTheme.typography.body
    Box(
        modifier =
            modifier
                .focusRing(shape = shape, placement = FocusRingPlacement.Outside)
                .clip(shape)
                .then(
                    if (selected) {
                        Modifier
                            .background(colors.accent.tint)
                            .border(HemisphereSizes.border, colors.accent.fill, shape)
                    } else {
                        Modifier
                    },
                ).selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .heightIn(min = HemisphereSizes.settingChip)
                .padding(horizontal = HemisphereSpacing.s, vertical = HemisphereSpacing.xs),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            style = if (selected) body.copy(fontWeight = HemisphereTheme.typography.heading.fontWeight) else body,
            color = if (selected) colors.textPrimary else colors.textSecondary,
            textAlign = TextAlign.Center,
        )
    }
}

/** The 8 accents as round swatches (prototype `.swatches`). The selected one has a ring and a check. */
@Composable
internal fun AccentSwatches(
    selected: Accent,
    onChoose: (Accent) -> Unit,
) {
    FlowRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(
                    // The first dot starts under the titles; its touch target reaches further out.
                    start = HemisphereSpacing.l - (HemisphereSizes.swatch - HemisphereSizes.swatchDot) / 2,
                    top = HemisphereSpacing.xs,
                    bottom = HemisphereSpacing.m,
                ).selectableGroup(),
    ) {
        Accent.entries.forEach { accent ->
            Swatch(accent, selected = accent == selected, onClick = { onChoose(accent) })
        }
    }
}

@Composable
private fun Swatch(
    accent: Accent,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = HemisphereTheme.colors.accents.getValue(accent.token())
    val name = stringResource(accent.label())
    Box(
        modifier =
            Modifier
                .size(HemisphereSizes.swatch)
                .focusRing(shape = CircleShape, placement = FocusRingPlacement.Outside)
                .clip(CircleShape)
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
                .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(HemisphereSizes.swatchDot).background(colors.fill, CircleShape))
        if (selected) {
            Box(
                Modifier
                    .matchParentSize()
                    .padding(HemisphereSizes.swatchRing)
                    .border(HemisphereSizes.swatchRing, colors.fill, CircleShape),
            )
            Icon(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = null,
                tint = colors.onFill,
            )
        }
    }
}
