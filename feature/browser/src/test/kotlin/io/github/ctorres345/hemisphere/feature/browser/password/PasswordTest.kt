package io.github.ctorres345.hemisphere.feature.browser.password

import android.os.Bundle
import android.os.Parcel
import androidx.lifecycle.SavedStateHandle
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.ArchivePassword
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.insideArchive
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModel
import io.github.ctorres345.hemisphere.feature.browser.BrowserViewModelFixture
import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent
import io.github.ctorres345.hemisphere.feature.browser.selection.SelectionAction
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The password of an archive (HEM-135): when it is asked for, and what goes on once it is right. */
@OptIn(ExperimentalCoroutinesApi::class) // advanceUntilIdle
@RunWith(RobolectricTestRunner::class) // Android's file types, and saved panes are a Bundle.
@Config(sdk = [34])
class PasswordTest : BrowserViewModelFixture() {
    private val zip = home.child("games.zip")
    private val inside = zip.insideArchive()

    @Before
    fun fill() {
        provider.addFolder(home, folder("Music"), file("games.zip"))
        provider.addFolder(inside, file("read.me"))
        volumes.locked[zip] = "secret"
    }

    private val BrowserViewModel.prompt get() = state.value.passwords.prompt

    private val BrowserViewModel.names get() = tab.listing.entries.map { it.name }

    private fun BrowserViewModel.unlock(password: String) =
        onIntent(BrowserIntent.Password(PasswordIntent.Submit(ArchivePassword(password))))

    private fun BrowserViewModel.leave() = onIntent(BrowserIntent.Password(PasswordIntent.Dismiss))

    private fun BrowserViewModel.extract() =
        send(PaneIntent.Act(SelectionAction.Extract, from = home, entry = file("games.zip")))

    @Test
    fun `looking into a locked archive asks, a wrong password asks again and the right one shows what is inside`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.open("games.zip")
            assertEquals(zip, viewModel.prompt?.archive)

            viewModel.unlock("wrong")
            assertEquals(FsError.PasswordNeeded, viewModel.prompt?.refusal)
            assertEquals(FsError.PasswordNeeded, viewModel.tab.listing.error)

            viewModel.unlock("secret")
            assertNull(viewModel.prompt)
            assertEquals(listOf("read.me"), viewModel.names)
        }

    @Test
    fun `an archive left locked asks again only when the user wants that`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.open("games.zip")
            viewModel.leave()
            assertNull(viewModel.prompt)

            viewModel.send(PaneIntent.Retry)
            assertEquals(FsError.PasswordNeeded, viewModel.tab.listing.error)
            assertNull(viewModel.prompt)

            viewModel.send(PaneIntent.EnterPassword)
            assertNotNull(viewModel.prompt)
            viewModel.leave()
            viewModel.send(PaneIntent.Back)
            viewModel.open("games.zip")
            assertNotNull(viewModel.prompt)
        }

    @Test
    fun `a locked archive is extracted once its password is right, and not before`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.extract()
            advanceUntilIdle()
            assertEquals(zip, viewModel.prompt?.archive)

            viewModel.unlock("wrong")
            advanceUntilIdle()
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)

            viewModel.unlock("secret")
            advanceUntilIdle()
            assertNull(viewModel.prompt)
            assertEquals(JobRequest(JobKind.Extract, listOf(zip), home, newName = "games"), jobs.enqueued.single())
        }

    @Test
    fun `a dialog that was left extracts nothing, and another problem is told as such`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.extract()
            advanceUntilIdle()
            provider.delete(zip)
            viewModel.unlock("secret")
            assertEquals(FsError.NotFound, viewModel.prompt?.refusal)

            viewModel.leave()
            advanceUntilIdle()
            assertNull(viewModel.prompt)
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
        }

    @Test
    fun `the dialog goes when its pane leaves the archive`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.open("games.zip")
            viewModel.send(PaneIntent.Back)

            assertNull(viewModel.prompt)
        }

    @Test
    fun `the password is not in the state, nor in what Android saves of it`() =
        runTest(main.dispatcher) {
            val handle = SavedStateHandle()
            val viewModel = viewModel(savedState = handle)
            viewModel.open("games.zip")
            for (password in listOf("secret2", "secret")) {
                viewModel.unlock(password)

                assertFalse("secret" in viewModel.state.value.toString())
                val saved = handle.savedStateProvider().saveState().written()
                assertTrue("games.zip" in saved)
                assertFalse("secret" in saved)
            }
            val submitted = BrowserIntent.Password(PasswordIntent.Submit(ArchivePassword("secret")))
            assertFalse("secret" in submitted.toString())
        }

    /** The bytes Android would keep, as text: strings are in there with two bytes for each letter. */
    private fun Bundle.written(): String {
        val parcel = Parcel.obtain()
        parcel.writeBundle(this)
        val bytes = parcel.marshall()
        parcel.recycle()
        return String(bytes, Charsets.UTF_16LE) + String(bytes, 1, bytes.size - 1, Charsets.UTF_16LE) +
            String(bytes, Charsets.ISO_8859_1)
    }
}
