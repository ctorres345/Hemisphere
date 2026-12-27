package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.material3.Typography
import androidx.compose.runtime.Immutable
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit

/** One typography token from `tokens/base.json`. Built only by ThemeTokens. */
@Immutable
internal data class TokenTextStyle(
    val fontSize: TextUnit,
    val lineHeight: TextUnit,
    val fontWeight: FontWeight,
)

/**
 * The five type tokens (docs/design-system.md §6). Android takes a letter the family does not have, such as a
 * Cyrillic or Japanese one, from the system's fonts.
 */
@Immutable
data class HemisphereTypography(
    val title: TextStyle,
    val heading: TextStyle,
    val body: TextStyle,
    val meta: TextStyle,
    val caption: TextStyle,
)

/** One variable font file. Each weight the app uses is an instance of it. */
@OptIn(ExperimentalTextApi::class)
private fun atkinsonFont(weight: FontWeight) =
    Font(
        R.font.atkinson_hyperlegible_next,
        weight,
        variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
    )

private val atkinson =
    FontFamily(
        atkinsonFont(ThemeTokens.typeBody.fontWeight),
        atkinsonFont(ThemeTokens.typeHeading.fontWeight),
    )

/** Centred, untrimmed line boxes, as CSS lays out the prototype's text (and as Material's styles do). */
private fun TokenTextStyle.toTextStyle() =
    TextStyle(
        fontFamily = atkinson,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

internal val hemisphereTypography =
    HemisphereTypography(
        title = ThemeTokens.typeTitle.toTextStyle(),
        heading = ThemeTokens.typeHeading.toTextStyle(),
        body = ThemeTokens.typeBody.toTextStyle(),
        // Tabular figures line sizes up in a column, as the prototype's .meta does.
        meta = ThemeTokens.typeMeta.toTextStyle().copy(fontFeatureSettings = "tnum"),
        caption = ThemeTokens.typeCaption.toTextStyle(),
    )

/** Material components read these slots, so each maps to the nearest token. */
internal fun HemisphereTypography.toMaterial(): Typography {
    val emphasized = body.copy(fontWeight = heading.fontWeight)
    return Typography(
        displayLarge = title,
        displayMedium = title,
        displaySmall = title,
        headlineLarge = title,
        headlineMedium = title,
        headlineSmall = title,
        titleLarge = title,
        titleMedium = heading,
        titleSmall = emphasized,
        bodyLarge = body,
        bodyMedium = body,
        bodySmall = meta,
        labelLarge = emphasized,
        labelMedium = meta,
        labelSmall = caption,
    )
}
