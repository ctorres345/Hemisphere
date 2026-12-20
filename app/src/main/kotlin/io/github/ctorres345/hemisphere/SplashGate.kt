package io.github.ctorres345.hemisphere

import io.github.ctorres345.hemisphere.core.model.Settings
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Keeps the splash screen up until the first themed frame is ready. It opens from the composition
 * ([HemisphereAppTheme]'s `onThemed`), not when the settings arrive: those reach the screen a frame
 * later, and that frame would be blank.
 */
internal class SplashGate(
    private val timeout: Duration = TIMEOUT,
) {
    var isOpen = false
        private set

    fun open() {
        isOpen = true
    }

    /**
     * [settings], starting with the defaults when nothing has been drawn after [timeout], so a read
     * that never ends shows the app instead of an endless splash. Once the gate is open the timeout
     * does nothing, so a slow read after a return to the app never replaces the theme on screen.
     */
    fun settingsOrDefaults(settings: Flow<Settings>): Flow<Settings> =
        channelFlow {
            val fallback =
                launch {
                    delay(timeout)
                    if (!isOpen) send(Settings.DEFAULT)
                }
            settings.collect {
                fallback.cancelAndJoin()
                send(it)
            }
        }

    private companion object {
        val TIMEOUT = 2.seconds
    }
}
