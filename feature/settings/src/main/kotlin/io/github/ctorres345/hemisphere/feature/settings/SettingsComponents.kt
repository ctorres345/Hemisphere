package io.github.ctorres345.hemisphere.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.Chip
import io.github.ctorres345.hemisphere.core.designsystem.FocusFillRipple
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereRowHeight
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.InputMode
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.Accent

/** A section title in the accent's text color (prototype `.sec`). */
@Composable
internal fun SectionHeader(text: String) {
    val caption = HemisphereTheme.typography.caption
    Text(
        text = text,
        style = caption.copy(fontWeight = HemisphereTheme.typography.heading.fontWeight),
        color = HemisphereTheme.colors.accent.text,
        modifier =
            Modifier
                .padding(
                    start = HemisphereSpacing.l,
                    end = HemisphereSpacing.l,
                    top = HemisphereSpacing.l,
                    bottom = HemisphereSpacing.xs,
                ).semantics { heading() },
    )
}

/** A tappable setting row that opens something, with an optional value at the end (prototype `.set-row`). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingLink(
    title: String,
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
) {
    CompositionLocalProvider(LocalRippleConfiguration provides FocusFillRipple) {
        SettingRow(
            title = title,
            hint = hint,
            value = value,
            modifier =
                modifier
                    .focusRing(fill = true)
                    .clip(HemisphereShapes.row)
                    .clickable(role = Role.Button, onClick = onClick),
        )
    }
}

/**
 * A setting's name and hint, with an optional value at the end (prototype `.set-row`). Read as one
 * item by TalkBack; [modifier] makes it tappable.
 */
@Composable
internal fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    value: String? = null,
) {
    val gamepad = LocalInputMode.current == InputMode.Gamepad
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                // The row's margin, outside its ring and press highlight (prototype `.set-row` margin-inline).
                .padding(horizontal = HemisphereSpacing.xs)
                .then(modifier)
                .semantics(mergeDescendants = true) {}
                // Shorter with a gamepad, as the prototype's `.dev[data-in="pad"] .set-row` (48dp).
                .heightIn(min = if (gamepad) HemisphereRowHeight.default else HemisphereSizes.settingRow)
                .padding(horizontal = HemisphereSpacing.l, vertical = HemisphereSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = HemisphereTheme.typography.body, color = HemisphereTheme.colors.textPrimary)
            if (hint != null) {
                Text(hint, style = HemisphereTheme.typography.meta, color = HemisphereTheme.colors.textSecondary)
            }
        }
        if (value != null) {
            Text(value, style = HemisphereTheme.typography.meta, color = HemisphereTheme.colors.textSecondary)
        }
    }
}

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
