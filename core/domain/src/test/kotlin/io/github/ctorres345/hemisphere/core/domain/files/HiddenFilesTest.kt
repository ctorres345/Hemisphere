package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.FsCall
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.fs.testing.folder
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Listing
import io.github.ctorres345.hemisphere.core.testing.FakeFolderViewRepository
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Files whose name starts with a dot, in a folder's listing. */
@OptIn(ExperimentalCoroutinesApi::class) // advanceUntilIdle
class HiddenFilesTest {
    private val dispatcher = StandardTestDispatcher()
    private val settings = FakeSettingsRepository()
    private val home = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    private val provider =
        InMemoryProvider().apply {
            addFolder(home, folder(".git"), file(".nomedia"), file("a.txt"), folder(".Trash-hemisphere"))
        }
    private val observe =
        ObserveFolderUseCase(
            FakeVolumeRepository(provider, home),
            FakeFolderViewRepository(),
            FakeJobQueue(),
            settings,
            dispatcher,
        )

    private fun Listing.names() = entries.map { it.name }

    @Test
    fun `hidden files are left out until the user shows them, and the app's own files stay out`() =
        runTest(dispatcher) {
            val seen = mutableListOf<Listing>()
            val job = launch { observe(home).collect { seen += it } }
            advanceUntilIdle()
            assertEquals(listOf("a.txt"), seen.last().names())
            assertEquals(false to 2, seen.last().run { showsHidden to hiddenLeftOut })

            settings.setShowHiddenFiles(true)
            advanceUntilIdle()
            assertEquals(listOf(".git", ".nomedia", "a.txt"), seen.last().names())
            assertEquals(true to 0, seen.last().run { showsHidden to hiddenLeftOut })

            settings.setShowHiddenFiles(false)
            advanceUntilIdle()
            job.cancel()
            assertEquals(listOf("a.txt"), seen.last().names())
        }

    @Test
    fun `the switch does not read the folder again`() =
        runTest(dispatcher) {
            val seen = mutableListOf<Listing>()
            val job = launch { observe(home).collect { seen += it } }
            advanceUntilIdle()
            provider.stallNext(FsCall.List)

            settings.setShowHiddenFiles(true)
            advanceUntilIdle()
            job.cancel()

            assertEquals(3, seen.last().entries.size)
        }

    @Test
    fun `a caller that needs every file gets the hidden ones whatever the switch says`() =
        runTest(dispatcher) {
            val listing = observe(home, withHidden = true).first { it.complete }

            assertEquals(listOf(".git", ".nomedia", "a.txt"), listing.names())
        }
}
