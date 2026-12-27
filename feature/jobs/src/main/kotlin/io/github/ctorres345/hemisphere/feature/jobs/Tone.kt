package io.github.ctorres345.hemisphere.feature.jobs

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.R as DesignSystemR

internal enum class Tone(
    @param:DrawableRes val icon: Int,
) {
    Warning(DesignSystemR.drawable.ic_info),
    Danger(DesignSystemR.drawable.ic_info),
}

@Composable
internal fun IconStateLabel(
    tone: Tone,
    @StringRes text: Int,
    modifier: Modifier = Modifier,
) = IconStateLabel(tone, stringResource(text), modifier)

@Composable
internal fun IconStateLabel(
    tone: Tone,
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = HemisphereTheme.typography.meta,
) {
    val colors = HemisphereTheme.colors
    val color =
        when (tone) {
            Tone.Warning -> colors.warning
            Tone.Danger -> colors.danger
        }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        Icon(painterResource(tone.icon), contentDescription = null, tint = color)
        Text(text, style = style, color = color)
    }
}
