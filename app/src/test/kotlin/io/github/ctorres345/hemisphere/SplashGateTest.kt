package io.github.ctorres345.hemisphere

import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.ThemeSetting
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.seconds

/** When the splash screen goes away: with the saved theme, or with the defaults after the timeout. */
@OptIn(ExperimentalCoroutinesApi::class)
class SplashGateTest {
    private val saved = Settings(theme = ThemeSetting.AMOLED)
    private val source = MutableSharedFlow<Settings>()
    private val shown = mutableListOf<Settings>()
    private val gate = SplashGate(timeout = 2.seconds)

    /** Shows the settings as the app does: the first one drawn opens the gate. */
    private fun TestScope.showApp() {
        backgroundScope.launch {
            gate.settingsOrDefaults(source).collect {
                shown += it
                gate.open()
            }
        }
        runCurrent()
    }

    @Test
    fun `the splash stays until the settings load, then shows them and never the defaults`() =
        runTest {
            showApp()
            advanceTimeBy(1.seconds)
            assertFalse(gate.isOpen)

            source.emit(saved)
            runCurrent()
            assertTrue(gate.isOpen)
            advanceTimeBy(10.seconds)

            assertEquals(listOf(saved), shown)
        }

    @Test
    fun `settings that never load release the splash with the defaults after the timeout`() =
        runTest {
            showApp()
            advanceTimeBy(2.seconds)
            assertFalse(gate.isOpen)

            runCurrent()

            assertTrue(gate.isOpen)
            assertEquals(listOf(Settings.DEFAULT), shown)
        }

    @Test
    fun `settings that load after the timeout replace the defaults`() =
        runTest {
            showApp()
            advanceTimeBy(3.seconds)
            source.emit(saved)
            runCurrent()

            assertEquals(listOf(Settings.DEFAULT, saved), shown)
        }

    @Test
    fun `a slow read once the app is on screen keeps the theme it has`() =
        runTest {
            gate.open()
            showApp()
            advanceTimeBy(10.seconds)

            assertEquals(emptyList<Settings>(), shown)
        }
}
