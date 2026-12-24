package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LifecycleStartEffect

/**
 * Tells the ViewModel when the screen shows and hides, so folders are watched only while it shows, and
 * each time it resumes, so a folder that cannot be watched is read again. Effects run in order, and
 * `Started` must come first: it decides whether `Resumed` reads again.
 */
@Composable
internal fun ReportLifecycle(onIntent: (BrowserIntent) -> Unit) {
    val currentOnIntent by rememberUpdatedState(onIntent)
    LifecycleStartEffect(Unit) {
        currentOnIntent(BrowserIntent.Started)
        onStopOrDispose { currentOnIntent(BrowserIntent.Stopped) }
    }
    LifecycleResumeEffect(Unit) {
        currentOnIntent(BrowserIntent.Resumed)
        onPauseOrDispose {}
    }
}
