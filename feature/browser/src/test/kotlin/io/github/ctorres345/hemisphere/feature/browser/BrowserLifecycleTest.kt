package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The screen reports when it shows and hides, so the ViewModel can stop watching folders. */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34])
class BrowserLifecycleTest {
    @get:Rule
    val compose = createComposeRule()

    private val owner =
        object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry(this)
        }
    private val home = FsPath.root(VolumeId("v"))
    private val state = BrowserUiState(panes = PaneId.entries.associateWith { PaneState.on(home) })
    private val sent = mutableListOf<BrowserIntent>()

    @Test
    fun `leaving the screen and coming back sends Stopped, then Started before Resumed`() {
        moveTo(Lifecycle.State.RESUMED)
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                HemisphereTheme { BrowserScreen(state, onIntent = { sent += it }) }
            }
        }
        assertEquals(listOf(BrowserIntent.Started, BrowserIntent.Resumed), takeLifecycleIntents())

        moveTo(Lifecycle.State.CREATED)
        assertEquals(listOf(BrowserIntent.Stopped), takeLifecycleIntents())

        moveTo(Lifecycle.State.RESUMED)
        assertEquals(listOf(BrowserIntent.Started, BrowserIntent.Resumed), takeLifecycleIntents())
    }

    private fun moveTo(state: Lifecycle.State) = compose.runOnUiThread { owner.lifecycle.currentState = state }

    private fun takeLifecycleIntents(): List<BrowserIntent> {
        compose.waitForIdle()
        val reported = setOf(BrowserIntent.Started, BrowserIntent.Stopped, BrowserIntent.Resumed)
        return sent.filter { it in reported }.also { sent.clear() }
    }
}
