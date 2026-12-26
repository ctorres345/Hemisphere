package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import kotlinx.coroutines.delay
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class SheetWindowTest {
    @get:Rule
    val compose = createComposeRule()

    /** When what is in the sheet grows, in milliseconds after it opened. */
    private var growsAfter by mutableStateOf(0L)

    @Test
    fun `a sheet that grows at any moment of its opening ends at the end of the screen`() {
        compose.setContent {
            HemisphereTheme {
                key(growsAfter) { SheetWindow(onClose = {}) { GrowingContent(it) } }
            }
        }
        val tooLow =
            (0L..OPENED step FRAME).filter { moment ->
                compose.runOnUiThread { growsAfter = moment }
                compose.waitForIdle()
                compose.mainClock.advanceTimeBy(2 * OPENED)
                compose.waitForIdle()
                compose
                    .onNodeWithText("End")
                    .getBoundsInRoot()
                    .bottom.value != SCREEN
            }

        assertEquals(emptyList<Long>(), tooLow)
    }

    @Composable
    private fun GrowingContent(modifier: Modifier = Modifier) {
        var isWhole by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            delay(growsAfter)
            isWhole = true
        }
        Column(modifier) {
            Box(Modifier.height(if (isWhole) HemisphereSizes.sheetWidth else HemisphereSizes.topBar))
            Text("End")
        }
    }

    private companion object {
        /** The height in the qualifiers, in dp. */
        const val SCREEN = 914f

        /** Half a frame, so that none is left out, and more time than the sheet takes to slide in. */
        const val FRAME = 8L
        const val OPENED = 600L
    }
}
