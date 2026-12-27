package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme

/** The entry that is there and the one that comes in, side by side: a line for each thing that tells them apart. */
@Composable
internal fun ConflictTable(
    question: ConflictQuestion,
    modifier: Modifier = Modifier,
) {
    val details = question.conflict.details
    val context = LocalContext.current
    val facts = remember(details, context) { details.facts(context) }
    if (facts.isEmpty()) {
        Text(
            text = stringResource(R.string.conflict_no_details),
            style = HemisphereTheme.typography.body,
            color = HemisphereTheme.colors.textSecondary,
            modifier = modifier,
        )
        return
    }
    val folder = details.folder
    val existing =
        if (folder == null) {
            stringResource(R.string.conflict_existing)
        } else {
            stringResource(R.string.conflict_existing_in, folder)
        }
    val incoming = stringResource(question.job.kind.incomingText)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.s)) {
        TableRow {
            Spacer(Modifier.weight(LABEL_SHARE))
            ColumnTitle(existing)
            ColumnTitle(incoming)
        }
        facts.forEach { fact ->
            val label = stringResource(fact.label)
            val words = stringResource(R.string.conflict_row, label, existing, fact.existing, incoming, fact.incoming)
            TableRow(Modifier.semantics(mergeDescendants = true) { contentDescription = words }) {
                Text(
                    text = label,
                    style = HemisphereTheme.typography.body,
                    color = HemisphereTheme.colors.textSecondary,
                    modifier = Modifier.weight(LABEL_SHARE),
                )
                Value(fact.existing)
                Value(fact.incoming)
            }
        }
    }
}

@Composable
private fun TableRow(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.m), content = content)
}

@Composable
private fun RowScope.ColumnTitle(text: String) {
    Text(
        text = text,
        style = HemisphereTheme.typography.body,
        fontWeight = HemisphereTheme.typography.heading.fontWeight,
        color = HemisphereTheme.colors.textPrimary,
        modifier = Modifier.weight(1f),
    )
}

@Composable
private fun RowScope.Value(text: String) {
    Text(
        text = text,
        style = HemisphereTheme.typography.body,
        color = HemisphereTheme.colors.textPrimary,
        modifier = Modifier.weight(1f),
    )
}

/** How wide the first column is, beside the 1 of each of the other two. */
private const val LABEL_SHARE = 0.5f
