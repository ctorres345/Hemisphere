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
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.R as DesignSystemR

internal enum class Tone(
    @param:DrawableRes val icon: Int,
) {
    Success(R.drawable.ic_ok),
    Warning(DesignSystemR.drawable.ic_info),
    Danger(DesignSystemR.drawable.ic_info),
    Plain(DesignSystemR.drawable.ic_info),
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
) {
    val colors = HemisphereTheme.colors
    val color =
        when (tone) {
            Tone.Success -> colors.success
            Tone.Warning -> colors.warning
            Tone.Danger -> colors.danger
            Tone.Plain -> colors.textSecondary
        }
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        Icon(painterResource(tone.icon), contentDescription = null, tint = color)
        Text(text, style = HemisphereTheme.typography.meta, color = color)
    }
}
