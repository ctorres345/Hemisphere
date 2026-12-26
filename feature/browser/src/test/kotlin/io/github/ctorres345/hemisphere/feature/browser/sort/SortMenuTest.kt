package io.github.ctorres345.hemisphere.feature.browser.sort

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.model.FolderSort
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserScreen
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.isFromUser
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneId
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneState
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The sort menu on screen: what it marks, what a choice sends, and where the list goes after one. */
@RunWith(RobolectricTestRunner::class)
// Robolectric needs Java 21 for API 35 and up; the build runs on JDK 17 (ADR 0003).
@Config(sdk = [34], qualifiers = "w411dp-h914dp-port-hdpi")
class SortMenuTest {
    @get:Rule
    val compose = createComposeRule()

    private val root = FsPath.root(VolumeId("v"))
    private val files = (1..100).map { file("$it.txt") }
    private val bySize = FolderSort(FolderSort.Field.Size, descending = true)
    private val intents = mutableListOf<PaneIntent>()
    private var tab by mutableStateOf(tab(FolderSort.DEFAULT))

    private fun tab(sort: FolderSort?) =
        TabState(
            backStack = listOf(root),
            listing = Listing(if (sort?.descending == true) files.reversed() else files, complete = true, sort = sort),
        )

    private fun show() =
        compose.setContent {
            HemisphereTheme {
                BrowserScreen(
                    state = BrowserUiState(panes = mapOf(PaneId.Left to PaneState(listOf(tab)))),
                    onIntent = {
                        if (it is BrowserIntent.Pane && it.isFromUser) {
                            intents += it.intent
                        }
                    },
                )
            }
        }

    private fun openMenu() = compose.onNodeWithContentDescription("Sort").performClick()

    @Test
    fun `the menu marks the saved field and direction`() {
        tab = tab(bySize)
        show()
        openMenu()

        listOf("Size", "Descending").forEach { compose.onNodeWithText(it).assertIsSelected() }
        for (other in listOf("Name", "Date modified", "Type", "Ascending")) {
            compose.onNodeWithText(other).assertIsNotSelected()
        }
    }

    @Test
    fun `the button waits until the saved sort is known`() {
        tab = tab(null)
        show()
        compose.onNodeWithContentDescription("Sort").assertIsNotEnabled()

        tab = tab(bySize)
        compose.onNodeWithContentDescription("Sort").assertIsEnabled()
    }

    @Test
    fun `a new field keeps the direction, and closes the menu`() {
        tab = tab(bySize)
        show()
        openMenu()
        compose.onNodeWithText("Date modified").performClick()

        assertEquals(listOf(PaneIntent.Sort(FolderSort(FolderSort.Field.Date, descending = true), root)), intents)
        compose.onNodeWithText("Date modified").assertDoesNotExist()
    }

    @Test
    fun `a new direction keeps the field`() {
        tab = tab(bySize)
        show()
        openMenu()
        compose.onNodeWithText("Ascending").performClick()

        assertEquals(listOf(PaneIntent.Sort(FolderSort(FolderSort.Field.Size), root)), intents)
    }

    @Test
    fun `a new sort shows the top of the list`() {
        show()
        compose.onNodeWithText("1.txt").assertIsDisplayed()

        tab = tab(bySize)

        compose.onNodeWithText("100.txt").assertIsDisplayed()
    }

    @Test
    fun `a refresh in the same sort keeps the place in the list`() {
        show()
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(60)

        tab = tab.copy(listing = tab.listing.copy(entries = files - files.first()))

        compose.onNodeWithText("62.txt").assertIsDisplayed()
    }

    @Test
    fun `a folder Android keeps private has no sort button`() {
        tab = tab(null).copy(lock = FolderLock(locked = true))
        show()

        compose.onNodeWithContentDescription("Sort").assertDoesNotExist()
    }
}
