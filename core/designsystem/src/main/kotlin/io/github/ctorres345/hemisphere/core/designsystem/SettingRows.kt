package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

/** A section title in the accent's text color (prototype `.sec`). */
@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
) {
    val caption = HemisphereTheme.typography.caption
    Text(
        text = text,
        style = caption.copy(fontWeight = HemisphereTheme.typography.heading.fontWeight),
        color = HemisphereTheme.colors.accent.text,
        modifier =
            modifier
                .padding(
                    start = HemisphereSpacing.l,
                    end = HemisphereSpacing.l,
                    top = HemisphereSpacing.l,
                    bottom = HemisphereSpacing.xs,
                ).semantics { heading() },
    )
}

/** A tappable setting row that opens something, with an optional value at the end (prototype `.set-row`). */
@Composable
fun SettingLink(
    title: String,
    hint: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
) {
    FocusFill {
        SettingRow(
            title = title,
            hint = hint,
            value = value,
            modifier = modifier.settingFocus().clickable(role = Role.Button, onClick = onClick),
        )
    }
}

/** A setting that is on or off. The whole row is the switch, as TalkBack and a gamepad see it. */
@Composable
fun SettingSwitch(
    title: String,
    hint: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    FocusFill {
        SettingRow(
            title = title,
            hint = hint,
            modifier = modifier.settingFocus().toggleable(checked, role = Role.Switch, onValueChange = onChange),
            trailing = { Switch(checked = checked, onCheckedChange = null) },
        )
    }
}

/** The ring already shows the focus, so the row's ripple leaves it out. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FocusFill(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalRippleConfiguration provides FocusFillRipple, content)
}

private fun Modifier.settingFocus(): Modifier = focusRing(fill = true).clip(HemisphereShapes.row)

/**
 * A setting's name and hint, with an optional value or control at the end (prototype `.set-row`). Read as one
 * item by TalkBack; [modifier] makes it tappable.
 */
@Composable
fun SettingRow(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    value: String? = null,
    trailing: (@Composable () -> Unit)? = null,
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
        trailing?.invoke()
    }
}
