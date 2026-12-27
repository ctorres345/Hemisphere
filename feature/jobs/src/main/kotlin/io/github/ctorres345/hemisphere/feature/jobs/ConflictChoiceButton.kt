package io.github.ctorres345.hemisphere.feature.jobs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.CompactButtons
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.model.ConflictChoice

/**
 * An answer to a conflict, as wide as the sheet, with what it does under its name. Keep both, which loses nothing, is
 * the main one. A Replace that deletes for good says so in `danger`.
 */
@Composable
internal fun ConflictChoiceButton(
    choice: ConflictChoice,
    question: ConflictQuestion,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = HemisphereTheme.colors
    val isMain = choice == ConflictChoice.KeepBoth
    val isDanger = choice == ConflictChoice.Replace && question.conflict.details.permanent
    val content =
        when {
            isMain -> colors.accent.onFill
            isDanger -> colors.danger
            else -> colors.textPrimary
        }
    CompactButtons {
        Button(
            onClick = onClick,
            shape = HemisphereShapes.row,
            colors =
                ButtonDefaults.buttonColors(
                    containerColor = if (isMain) colors.accent.fill else colors.surfaceControl,
                    contentColor = content,
                ),
            contentPadding = PaddingValues(horizontal = HemisphereSpacing.l, vertical = HemisphereSpacing.s),
            modifier = modifier.fillMaxWidth().focusRing(placement = FocusRingPlacement.Outside),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(HemisphereSizes.choiceGap)) {
                Text(stringResource(choice.buttonText), style = HemisphereTheme.typography.heading)
                Text(
                    text = question.resultOf(choice),
                    style = HemisphereTheme.typography.body,
                    color = if (isMain || isDanger) content else colors.textSecondary,
                )
            }
        }
    }
}
