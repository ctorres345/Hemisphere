package io.github.ctorres345.hemisphere.feature.trash

import android.database.sqlite.SQLiteException
import androidx.lifecycle.viewModelScope
import io.github.ctorres345.hemisphere.core.domain.files.ObserveVolumesUseCase
import io.github.ctorres345.hemisphere.core.domain.settings.ObserveSettingsUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.DeleteFromTrashUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.EmptyTrashUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.ObserveTrashUseCase
import io.github.ctorres345.hemisphere.core.domain.trash.RestoreFromTrashUseCase
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.EnqueueResult
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.LayoutPin
import io.github.ctorres345.hemisphere.core.model.Orientation
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.core.model.TrashItem
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import io.github.ctorres345.hemisphere.core.testing.FakeSettingsRepository
import io.github.ctorres345.hemisphere.core.testing.FakeTrashRepository
import io.github.ctorres345.hemisphere.core.testing.MainDispatcherRule
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.folder
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.internal
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.iso
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.items
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.lost
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.notes
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.sdCard
import io.github.ctorres345.hemisphere.feature.trash.TrashSamples.zip
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Real use cases over a fake Trash, fake volumes and a queue that runs nothing. No mocks. */
class TrashViewModelTest {
    @get:Rule
    val main = MainDispatcherRule()

    private val trash = FakeTrashRepository(items)
    private val volumes =
        FakeVolumeRepository().apply {
            TrashSamples.volumes.forEach { mount(it, InMemoryProvider()) }
        }
    private val settings = FakeSettingsRepository()
    private val jobs = FakeJobQueue()

    private fun viewModel(queue: JobQueue = jobs) =
        TrashViewModel(
            ObserveTrashUseCase(trash),
            ObserveVolumesUseCase(volumes),
            ObserveSettingsUseCase(settings),
            RestoreFromTrashUseCase(queue),
            DeleteFromTrashUseCase(queue),
            EmptyTrashUseCase(queue),
        )

    private fun TrashViewModel.select(vararg items: TrashItem) = items.forEach { onIntent(TrashIntent.Toggle(it)) }

    private val TrashViewModel.messageKind get() = state.value.message?.kind

    @Test
    fun `the screen follows Trash and the mounted volumes`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            assertEquals(listOf(zip, notes, folder, iso, lost), viewModel.state.value.items)

            volumes.unmount(sdCard.id)
            assertEquals(listOf(zip, notes, folder), viewModel.state.value.items)

            trash.items.value = emptyList()
            assertEquals(emptyList<TrashGroup>(), viewModel.state.value.groups)
        }

    @Test
    fun `at start Trash is not called empty before a slow card is known`() =
        runTest(main.dispatcher) {
            trash.items.value = listOf(iso)
            volumes.unmount(sdCard.id)
            val cardsKnown = volumes.startWithoutCards()
            val viewModel = viewModel()
            assertNull(viewModel.state.value.groups)

            volumes.mount(sdCard, InMemoryProvider())
            cardsKnown.complete(Unit)
            assertEquals(listOf(iso), viewModel.state.value.items)
        }

    @Test
    fun `the screen follows the saved settings`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            assertEquals(Settings.DEFAULT, viewModel.state.value.settings)

            settings.setLayoutPin(Orientation.Landscape, LayoutPin.Single)
            assertEquals(Settings(layoutPinLandscape = LayoutPin.Single), viewModel.state.value.settings)
        }

    @Test
    fun `Restore queues the selected items and leaves the selection`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(zip, iso)
            viewModel.onIntent(TrashIntent.Restore)

            assertEquals(listOf(JobRequest(JobKind.Restore, listOf(zip.place, iso.place))), jobs.enqueued)
            assertFalse(viewModel.state.value.selecting)
        }

    @Test
    fun `Restore with an item of unknown origin queues nothing`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(zip, lost)
            viewModel.onIntent(TrashIntent.Restore)

            assertEquals(emptyList<JobRequest>(), jobs.enqueued)
            assertTrue(viewModel.state.value.selecting)
        }

    @Test
    fun `Delete forever asks first, then queues the selected items, also of unknown origin`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(lost)
            viewModel.onIntent(TrashIntent.DeleteForever)
            viewModel.onIntent(TrashIntent.Dismiss)
            assertNull(viewModel.state.value.confirm)
            viewModel.onIntent(TrashIntent.Confirm)
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)

            viewModel.onIntent(TrashIntent.DeleteForever)
            viewModel.onIntent(TrashIntent.Confirm)
            assertEquals(listOf(JobRequest(JobKind.DeleteFromTrash, listOf(lost.place))), jobs.enqueued)
            assertNull(viewModel.state.value.confirm)
            assertFalse(viewModel.state.value.selecting)
        }

    @Test
    fun `Empty Trash asks first, then queues one job per volume`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.onIntent(TrashIntent.EmptyTrash)
            assertEquals(emptyList<JobRequest>(), jobs.enqueued)

            viewModel.onIntent(TrashIntent.Confirm)
            assertEquals(listOf("a1,a2,a3", "b1,b2"), jobs.enqueued.map { it.options })
            assertEquals(setOf(internal.id, sdCard.id), jobs.enqueued.mapTo(HashSet()) { it.roots.single().volume })
            assertNull(viewModel.messageKind)
        }

    @Test
    fun `items a job uses are reported and stay selected`() =
        runTest(main.dispatcher) {
            val viewModel = viewModel()
            viewModel.select(zip)
            jobs.refuseNext = true
            viewModel.onIntent(TrashIntent.Restore)
            assertEquals(TrashMessage.Kind.InUse, viewModel.messageKind)
            assertTrue(viewModel.state.value.selecting)

            jobs.refuseNext = true
            viewModel.onIntent(TrashIntent.EmptyTrash)
            viewModel.onIntent(TrashIntent.Confirm)
            assertEquals(TrashMessage.Kind.SomeInUse, viewModel.messageKind)
        }

    @Test
    fun `an item trashed after the user was asked is not deleted`() =
        runTest(main.dispatcher) {
            trash.items.value = items - zip
            val viewModel = viewModel()
            viewModel.onIntent(TrashIntent.EmptyTrash)
            trash.items.value = items
            viewModel.onIntent(TrashIntent.Confirm)

            assertEquals(listOf("a2,a3", "b1,b2"), jobs.enqueued.map { it.options })
        }

    /** Saves a job only once [saved] completes. */
    private class SlowQueue(
        private val jobs: FakeJobQueue,
    ) : JobQueue by jobs {
        val saved = CompletableDeferred<Unit>()
        var calls = 0

        override suspend fun enqueue(request: JobRequest): EnqueueResult {
            calls++
            saved.await()
            return jobs.enqueue(request)
        }
    }

    @Test
    fun `while a job is being saved the dialog stays open and new selections stay`() =
        runTest(main.dispatcher) {
            val slow = SlowQueue(jobs)
            val viewModel = viewModel(slow)
            viewModel.select(zip)
            viewModel.onIntent(TrashIntent.Restore)
            viewModel.select(iso)
            viewModel.onIntent(TrashIntent.EmptyTrash)
            viewModel.onIntent(TrashIntent.Confirm)
            assertTrue(viewModel.state.value.confirm is TrashConfirm.EmptyTrash)

            slow.saved.complete(Unit)
            assertEquals(listOf(iso), viewModel.state.value.selectedItems)
            viewModel.onIntent(TrashIntent.Confirm)
            assertNull(viewModel.state.value.confirm)
            assertEquals(3, jobs.enqueued.size)
        }

    @Test
    fun `leaving the screen while Empty Trash is being saved still empties every volume`() =
        runTest(main.dispatcher) {
            val slow = SlowQueue(jobs)
            val viewModel = viewModel(slow)
            viewModel.onIntent(TrashIntent.EmptyTrash)
            viewModel.onIntent(TrashIntent.Confirm)
            viewModel.viewModelScope.cancel()
            slow.saved.complete(Unit)

            assertEquals(listOf("a1,a2,a3", "b1,b2"), jobs.enqueued.map { it.options })
        }

    @Test
    fun `a second press while the job is being saved queues nothing more`() =
        runTest(main.dispatcher) {
            val slow = SlowQueue(jobs)
            val viewModel = viewModel(slow)
            viewModel.select(zip)
            viewModel.onIntent(TrashIntent.Restore)
            viewModel.onIntent(TrashIntent.Restore)
            slow.saved.complete(Unit)

            assertEquals(1, slow.calls)
            assertNull(viewModel.messageKind)
        }

    @Test
    fun `a job that cannot be saved says so and keeps the selection`() =
        runTest(main.dispatcher) {
            val broken =
                object : JobQueue by jobs {
                    override suspend fun enqueue(request: JobRequest): EnqueueResult = throw SQLiteException("full")
                }
            val viewModel = viewModel(broken)
            viewModel.select(zip)
            viewModel.onIntent(TrashIntent.Restore)

            assertEquals(TrashMessage.Kind.NotSaved, viewModel.messageKind)
            assertTrue(viewModel.state.value.selecting)
            viewModel.onIntent(TrashIntent.MessageShown(1))
            assertNull(viewModel.messageKind)
        }
}
