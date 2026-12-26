package io.github.ctorres345.hemisphere.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.Chip
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.Accent

/** One choice of several, saved on press (prototype `.segs` with `.chip` radios). */
@Composable
internal fun <T> ChoiceChips(
    choices: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onChoose: (T) -> Unit,
    selectedFocus: FocusRequester? = null,
) {
    FlowRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = HemisphereSpacing.l, end = HemisphereSpacing.l, bottom = HemisphereSpacing.s)
                .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        choices.forEach { choice ->
            val isSelected = choice == selected
            Chip(
                text = label(choice),
                selected = isSelected,
                press = { selectable(selected = isSelected, role = Role.RadioButton) { onChoose(choice) } },
                modifier =
                    if (isSelected &&
                        selectedFocus != null
                    ) {
                        Modifier.focusRequester(selectedFocus)
                    } else {
                        Modifier
                    },
            )
        }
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
                    start = HemisphereSpacing.m,
                    end = HemisphereSpacing.m,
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
