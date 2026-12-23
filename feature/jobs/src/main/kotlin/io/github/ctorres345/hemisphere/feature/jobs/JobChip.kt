package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing

/**
 * How many jobs are active and how far they are (prototype `.qchip`), or that one waits for an answer. Opens
 * the queue sheet, or that question.
 */
@Composable
internal fun JobChip(
    chip: ChipState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val shape = HemisphereShapes.chip
    val percent = chip.percent.takeUnless { chip.waiting }
    val label =
        when {
            chip.waiting -> pluralStringResource(R.plurals.queue_chip_label_waiting, chip.jobs, chip.jobs)
            percent == null -> pluralStringResource(R.plurals.queue_chip_label, chip.jobs, chip.jobs)
            else -> pluralStringResource(R.plurals.queue_chip_label_percent, chip.jobs, chip.jobs, percent)
        }
    Row(
        modifier =
            modifier
                // 32dp in layout; touch still reaches 48dp, since Compose widens a small target's hit area.
                .focusRing(shape = shape, placement = FocusRingPlacement.Outside)
                .clip(shape)
                .background(colors.accent.tint)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label }
                .heightIn(min = HemisphereSizes.queueChip)
                .padding(horizontal = HemisphereSpacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        Icon(
            painterResource(if (chip.waiting) R.drawable.ic_info else R.drawable.ic_queue),
            contentDescription = null,
            tint = colors.textPrimary,
        )
        Text(
            text =
                when {
                    chip.waiting -> stringResource(R.string.queue_chip_waiting, chip.jobs)
                    percent == null -> chip.jobs.toString()
                    else -> stringResource(R.string.queue_chip_percent, chip.jobs, percent)
                },
            style = HemisphereTheme.typography.meta,
            color = colors.textPrimary,
            maxLines = 1,
        )
        if (percent != null) {
            ProgressTrack(
                percent,
                Modifier.width(HemisphereSizes.queueChipBarWidth).height(HemisphereSizes.queueChipBar),
            )
        }
    }
}

/** A progress bar in `accent.fill` on `border.default` (prototype `.prog`). Empty while [percent] is null. */
@Composable
internal fun ProgressTrack(
    percent: Int?,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    Box(modifier.clip(CircleShape).background(colors.borderDefault)) {
        Box(Modifier.fillMaxWidth((percent ?: 0) / FULL).fillMaxHeight().background(colors.accent.fill))
    }
}

internal const val FULL = 100f
