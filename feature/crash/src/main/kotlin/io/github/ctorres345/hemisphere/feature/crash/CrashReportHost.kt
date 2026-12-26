package io.github.ctorres345.hemisphere.feature.crash

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ctorres345.hemisphere.core.designsystem.ConfirmAction
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.Report
import io.github.ctorres345.hemisphere.core.designsystem.ReportDialog
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStylePreviews

/** The report of the last crash over any screen, once per crash. `app` puts it at its root. */
@Composable
fun CrashReportHost(
    viewModel: CrashViewModel,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    CrashReportDialog(state, viewModel::onIntent, modifier)
}

/** Stateless: state in, intents out. The report stays open after Share, so it can go to a second app. */
@Composable
internal fun CrashReportDialog(
    state: CrashUiState,
    onIntent: (CrashIntent) -> Unit,
    modifier: Modifier = Modifier,
) {
    val report = state.report ?: return
    val context = LocalContext.current
    ReportDialog(
        report =
            Report(
                title = stringResource(R.string.crash_title),
                intro = stringResource(R.string.crash_intro),
                text = report,
            ),
        action =
            ConfirmAction(stringResource(R.string.crash_share)) { context.share(report) },
        onDismiss = { onIntent(CrashIntent.Close) },
        modifier = modifier,
    )
}

/** Offers the apps that take text. With none on the device, Android's share sheet says so itself. */
private fun Context.share(report: String) {
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, getString(R.string.crash_subject))
            .putExtra(Intent.EXTRA_TEXT, report)
    startActivity(Intent.createChooser(send, null))
}

@Preview
@Composable
private fun CrashReportPreview(
    @PreviewParameter(ThemeStylePreviews::class) style: ThemeStyle,
) {
    HemisphereTheme(style = style) {
        CrashReportDialog(CrashUiState(report = "java.lang.IllegalStateException"), onIntent = {})
    }
}
