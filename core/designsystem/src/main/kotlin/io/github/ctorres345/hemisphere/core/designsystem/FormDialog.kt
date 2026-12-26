package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** The look of a dialog with a text field (docs/design-system.md §13): [title] above [content], which scrolls. */
@Composable
fun FormDialog(
    title: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = HemisphereShapes.sheet,
            color = HemisphereTheme.colors.surfaceOverlay,
            contentColor = HemisphereTheme.colors.textPrimary,
            modifier =
                modifier
                    .padding(horizontal = HemisphereSpacing.l)
                    .widthIn(max = HemisphereSizes.sheetWidth)
                    .fillMaxWidth()
                    .reportsInput(),
        ) {
            Column(
                modifier =
                    Modifier
                        .semantics { paneTitle = title }
                        .verticalScroll(rememberScrollState())
                        .padding(HemisphereSpacing.l),
                verticalArrangement = Arrangement.spacedBy(HemisphereSpacing.m),
            ) {
                Text(title, style = HemisphereTheme.typography.title, modifier = Modifier.semantics { heading() })
                content()
            }
        }
    }
}

/** What is wrong with the field of a [FormDialog]. The line keeps its place while there is nothing to say. */
@Composable
fun FormProblem(
    problem: String?,
    modifier: Modifier = Modifier,
) {
    FormStatus(modifier) {
        if (problem != null) {
            val danger = HemisphereTheme.colors.danger
            Icon(painterResource(R.drawable.ic_dialog_problem), contentDescription = null, tint = danger)
            Text(problem, style = HemisphereTheme.typography.meta, color = danger)
        }
    }
}

/** The line under the field, which TalkBack says when it changes. */
@Composable
internal fun FormStatus(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Row(
        modifier =
            modifier
                .heightIn(min = HemisphereSpacing.l)
                .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.xs),
    ) { content() }
}
