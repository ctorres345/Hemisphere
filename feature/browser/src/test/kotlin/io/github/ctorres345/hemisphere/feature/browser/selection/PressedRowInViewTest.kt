package io.github.ctorres345.hemisphere.feature.browser.selection

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The bar of a new selection takes room from the list, and must not hide the row that was pressed. */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-hdpi")
class PressedRowInViewTest : BrowserViewModelFixture() {
    @get:Rule
    val compose = createComposeRule()

    private val names = List(ROWS) { "file %02d.txt".format(it) }

    @Before
    fun fillHome() {
        provider.addFolder(home, *names.map { file(it, size = 1) }.toTypedArray())
    }

    private fun show(dual: Boolean) {
        val viewModel = viewModel()
        compose.setContent {
            HemisphereTheme {
                val state by viewModel.state.collectAsState()
                BrowserScreen(state = state, onIntent = viewModel::onIntent)
            }
        }
        if (dual) viewModel.onIntent(BrowserIntent.WindowChanged(handheld))
        compose.waitForIdle()
    }

    // In Dual both panes show the folder: the first match is in the left one.
    private fun row(name: String) = compose.onAllNodes(hasText(name) and hasClickAction()).onFirst()

    private fun list() = compose.onAllNodes(hasScrollToIndexAction()).onFirst()

    private fun top(name: String): Dp = row(name).getUnclippedBoundsInRoot().top

    private fun bottom(name: String): Dp = row(name).getUnclippedBoundsInRoot().bottom

    private fun lastWholeRow(): String {
        val end = list().getUnclippedBoundsInRoot().bottom
        val shown = names.filter { compose.onAllNodes(hasText(it)).fetchSemanticsNodes().isNotEmpty() }
        return shown.last { bottom(it) <= end }
    }

    private fun longPress(name: String) {
        row(name).performTouchInput { longClick() }
        compose.waitForIdle()
    }

    private fun assertWholeInList(name: String) {
        row(name).assertIsDisplayed()
        val list = list().getUnclippedBoundsInRoot()
        assertTrue("$name ends at ${bottom(name)}, the list at ${list.bottom}", bottom(name) <= list.bottom)
        assertTrue("$name starts at ${top(name)}, the list at ${list.top}", top(name) >= list.top)
    }

    @Test
    fun `in Dual the last row in view stays in view when it is long-pressed`() {
        show(dual = true)
        val last = lastWholeRow()

        longPress(last)

        compose.onNode(hasText("1 selected", substring = true)).assertIsDisplayed()
        assertWholeInList(last)
    }

    @Test
    fun `it stays in view in the middle of a scrolled list too`() {
        show(dual = true)
        val lastBefore = lastWholeRow()
        list().performTouchInput { swipeUp(durationMillis = SLOW_SWIPE_MS) }
        compose.waitForIdle()
        val last = lastWholeRow()
        assertTrue("$last after $lastBefore", last > lastBefore && last != names.last())

        longPress(last)

        assertWholeInList(last)
    }

    @Test
    @Config(qualifiers = "w411dp-h914dp-port-420dpi")
    fun `in Single the action bar does not cover the row`() {
        show(dual = false)
        val last = lastWholeRow()

        longPress(last)

        assertWholeInList(last)
    }

    @Test
    fun `a row that stays in view anyway does not scroll the list`() {
        show(dual = true)
        val first = names.first()
        val offset = top(first) - list().getUnclippedBoundsInRoot().top

        longPress(names[1])

        assertEquals(offset, top(first) - list().getUnclippedBoundsInRoot().top)
    }
}

private const val ROWS = 60
private const val SLOW_SWIPE_MS = 2_000L
