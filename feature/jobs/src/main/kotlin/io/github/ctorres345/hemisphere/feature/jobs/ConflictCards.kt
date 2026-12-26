package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.model.ConflictSide
import io.github.ctorres345.hemisphere.core.designsystem.R as DesignSystemR

/** The entry that is there, and the one that comes in with how it differs (prototype `.cmp`). */
@Composable
internal fun Comparison(
    question: ConflictQuestion,
    modifier: Modifier = Modifier,
) {
    val details = question.conflict.details
    val folder = details.folder
    // One name is said above the cards. A rename, or a name in other letters, has two.
    val namesDiffer = details.source.name != details.target.name
    Row(
        modifier = modifier.height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        SideCard(
            label =
                if (folder == null) {
                    stringResource(R.string.conflict_existing)
                } else {
                    stringResource(R.string.conflict_existing_in, folder)
                },
            name = details.target.name.takeIf { namesDiffer },
            side = details.existing,
            modifier = Modifier.weight(1f),
        )
        SideCard(
            label = stringResource(question.job.kind.incomingText),
            name = details.source.name.takeIf { namesDiffer },
            side = details.incoming,
            modifier = Modifier.weight(1f),
            differences = question.differences(),
        )
    }
}

@Composable
private fun SideCard(
    label: String,
    name: String?,
    side: ConflictSide?,
    modifier: Modifier = Modifier,
    differences: List<Difference> = emptyList(),
) {
    val context = LocalContext.current
    val colors = HemisphereTheme.colors
    Column(
        modifier =
            modifier
                .fillMaxHeight()
                .background(colors.surfaceRaised, HemisphereShapes.row)
                .border(HemisphereSizes.border, colors.borderDefault, HemisphereShapes.row)
                .padding(HemisphereSpacing.m)
                .semantics(mergeDescendants = true) {},
        verticalArrangement = Arrangement.spacedBy(HemisphereSizes.compareGap),
    ) {
        Text(label, style = HemisphereTheme.typography.caption, color = colors.textSecondary)
        val lines = remember(side, context) { side.lines(context) }
        (listOfNotNull(name?.isolated()) + lines).forEach {
            Text(it, style = HemisphereTheme.typography.body, color = colors.textPrimary)
        }
        if (differences.isNotEmpty()) DifferenceTag(differences)
    }
}

@Composable
private fun DifferenceTag(differences: List<Difference>) {
    val colors = HemisphereTheme.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) {
        Icon(
            painter = painterResource(DesignSystemR.drawable.ic_info),
            contentDescription = null,
            tint = colors.textPrimary,
            modifier = Modifier.size(HemisphereSizes.compareIcon),
        )
        Text(
            text =
                differences
                    .map {
                        stringResource(
                            it.text,
                        )
                    }.joinToString(stringResource(R.string.queue_separator)),
            style = HemisphereTheme.typography.caption,
            color = colors.textPrimary,
        )
    }
}
