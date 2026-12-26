package io.github.ctorres345.hemisphere.feature.browser.grid

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.SelectionCheck
import io.github.ctorres345.hemisphere.core.model.LocatedEntry
import io.github.ctorres345.hemisphere.core.model.fileType
import io.github.ctorres345.hemisphere.feature.browser.RowLook
import io.github.ctorres345.hemisphere.feature.browser.RowMeta
import io.github.ctorres345.hemisphere.feature.browser.TypeTile
import io.github.ctorres345.hemisphere.feature.browser.preview.rememberPreview

/**
 * One file or folder in a grid [tileWidth] pixels wide: its preview or its type's icon, its name on two lines, then
 * what a row says at its end. While selecting, the check lies on the picture.
 */
@Composable
internal fun EntryTile(
    row: LocatedEntry,
    look: RowLook,
    tileWidth: Int,
    modifier: Modifier = Modifier,
) {
    val entry = row.entry
    Column(
        modifier = modifier.fillMaxWidth().padding(HemisphereSpacing.s),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f)) {
            TypeTile(
                type = entry.fileType,
                iconSize = HemisphereSizes.gridIcon,
                preview = rememberPreview(row, HemisphereSizes.gridPreview),
                modifier = Modifier.matchParentSize(),
            )
            if (look.selecting) {
                SelectionCheck(
                    look.selected,
                    // Its own ground: a picture can be of any color.
                    Modifier
                        .padding(HemisphereSpacing.s)
                        .background(HemisphereTheme.colors.surfaceCanvas, CircleShape),
                )
            }
        }
        Column(
            modifier = Modifier.heightIn(min = textHeight()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
        ) {
            TileName(entry.name, with(LocalDensity.current) { nameWidthIn(tileWidth) })
            RowMeta(entry, look)
        }
    }
}

/**
 * What the space around a tile in its column, and in the tile around its name, leaves of [tileWidth]. Each side is
 * rounded by itself, as the layout does: a name cut for one pixel more would take a third line.
 */
internal fun Density.nameWidthIn(tileWidth: Int): Int =
    (tileWidth - (HemisphereSpacing.xs.roundToPx() + HemisphereSpacing.s.roundToPx()) * 2).coerceAtLeast(0)

/** Room for the longest name and what is under it, so that the tiles of a line are as high as each other. */
@Composable
private fun textHeight(): Dp {
    val typography = HemisphereTheme.typography
    return with(LocalDensity.current) {
        val meta = maxOf(typography.meta.lineHeight.toDp(), HemisphereSizes.lockIcon)
        typography.body.lineHeight.toDp() * NAME_LINES + HemisphereSpacing.xs + meta
    }
}

/** TalkBack reads all of [name]. */
@Composable
private fun TileName(
    name: String,
    width: Int,
) {
    val style = HemisphereTheme.typography.body.copy(textAlign = TextAlign.Center)
    Text(
        text = rememberMiddleCut(name, width, style),
        style = style,
        color = HemisphereTheme.colors.textPrimary,
        maxLines = NAME_LINES,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.clearAndSetSemantics { text = AnnotatedString(name) },
    )
}

/**
 * [name] as it fits on two lines of [width] pixels, without its middle when it is longer, so that the ending stays.
 * `TextOverflow.MiddleEllipsis` does that for one line only.
 */
@Composable
private fun rememberMiddleCut(
    name: String,
    width: Int,
    style: TextStyle,
): String {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    return remember(measurer, name, width, style) {
        cutMiddle(name) { text ->
            val measured =
                measurer.measure(
                    text,
                    style,
                    maxLines = NAME_LINES,
                    constraints = Constraints(maxWidth = width),
                )
            !measured.hasVisualOverflow
        }
    }
}

/** The longest [name] with an ellipsis for its middle that [fits], or all of it when that does. */
internal fun cutMiddle(
    name: String,
    fits: (String) -> Boolean,
): String {
    // Each try measures the text: a name far too long for a tile is not tried in full.
    if (name.length <= MOST_SHOWN && fits(name)) return name
    var shortest = 0
    var longest = minOf(name.length - 1, MOST_SHOWN)
    while (shortest < longest) {
        val kept = (shortest + longest + 1) / 2
        if (fits(name.withoutMiddle(kept))) shortest = kept else longest = kept - 1
    }
    return name.withoutMiddle(shortest)
}

/** The first and last characters of this, [kept] of them, or one less to not cut an emoji in two. */
private fun String.withoutMiddle(kept: Int): String {
    val head = take(kept / 2)
    val tail = takeLast((kept + 1) / 2)
    return head.dropLastWhile { it.isHighSurrogate() } + ELLIPSIS + tail.dropWhile { it.isLowSurrogate() }
}

private const val NAME_LINES = 2

/** More characters than two lines of the widest tile hold. */
private const val MOST_SHOWN = 160
private const val ELLIPSIS = "\u2026"
