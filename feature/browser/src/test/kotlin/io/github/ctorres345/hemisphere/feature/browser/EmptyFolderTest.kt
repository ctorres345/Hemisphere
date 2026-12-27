package io.github.ctorres345.hemisphere.feature.browser

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.domain.files.FolderLock
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.pane.TabState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** What a folder without rows offers. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class EmptyFolderTest {
    @get:Rule
    val compose = createComposeRule()

    private val folder = FsPath.root(VolumeId("v")).child("Empty")
    private val sent = mutableListOf<PaneIntent>()

    private fun show(
        path: FsPath,
        lock: FolderLock = FolderLock(),
    ) = compose.setContent {
        val tab = TabState(listOf(path), listing = Listing(emptyList(), complete = true), lock = lock)
        HemisphereTheme { TabContent(tab, onIntent = { sent += it }) }
    }

    @Test
    fun `an empty folder starts a new folder in it`() {
        show(folder)

        compose.onNodeWithText("Paste files here, or start with a folder.").assertIsDisplayed()
        compose.onNodeWithText("New folder").performClick()

        assertEquals(listOf(PaneIntent.NewEntry(Entry.Kind.Folder, from = folder, suggestion = "New folder")), sent)
    }

    @Test
    fun `an empty folder in an archive offers nothing, as nothing can be put in it`() {
        show(folder.child("Roms.zip").insideArchive())

        compose.onNodeWithText("This folder is empty").assertIsDisplayed()
        compose.onNodeWithText("Paste files here, or start with a folder.").assertDoesNotExist()
        compose.onNodeWithText("New folder").assertDoesNotExist()
    }

    @Test
    fun `a private folder offers nothing`() {
        show(folder, FolderLock(locked = true))

        compose.onNodeWithText("New folder").assertDoesNotExist()
    }
}
