package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.fs.testing.file
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashSupport
import io.github.ctorres345.hemisphere.core.model.Capabilities
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobId
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.root
import io.github.ctorres345.hemisphere.core.testing.FakeJobQueue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class DeleteEntriesUseCaseTest {
    private val jobs = FakeJobQueue()
    private val volumes = FakeVolumeRepository()
    private val deleteEntries = DeleteEntriesUseCase(jobs, volumes, TrashSupport(volumes))
    private val home = volumes.homeFolder()
    private val entries = listOf(home.child("a.txt"), home.child("Games"))

    private fun entryOnSecondVolume(
        kind: Volume.Kind = Volume.Kind.SdCard,
        access: Volume.Access = Volume.Access.Ready,
        canMove: Boolean = true,
    ): FsPath {
        val capabilities = Capabilities(move = canMove)
        val volume = Volume(VolumeId("second"), "Second", kind, capabilities = capabilities, access = access)
        volumes.mount(volume, InMemoryProvider().apply { addFolder(volume.root(), file("a.txt")) })
        return volume.root().child("a.txt")
    }

    private fun assertNothingQueued() = assertEquals(emptyList<JobRequest>(), jobs.enqueued)

    @Test
    fun `on a volume with Trash the entries go to Trash in one job, without asking`() =
        runTest {
            assertEquals(DeleteEntriesResult.Queued(JobId(1)), deleteEntries(entries))
            assertEquals(listOf(JobRequest(JobKind.Trash, entries)), jobs.enqueued)
        }

    @Test
    fun `a volume that cannot move entries has no Trash, so it asks and queues nothing until confirmed`() =
        runTest {
            val entry = entryOnSecondVolume(canMove = false)

            assertEquals(DeleteEntriesResult.NeedsConfirmation(NoTrashReason.Storage), deleteEntries(listOf(entry)))
            assertNothingQueued()

            assertEquals(DeleteEntriesResult.Queued(JobId(1)), deleteEntries(listOf(entry), confirmed = true))
            assertEquals(listOf(JobRequest(JobKind.Delete, listOf(entry))), jobs.enqueued)
        }

    @Test
    fun `entries on several volumes go in one job, which asks first when one of them has no Trash`() =
        runTest {
            val onCard = entryOnSecondVolume()
            deleteEntries(entries + onCard)
            assertEquals(listOf(JobRequest(JobKind.Trash, entries + onCard)), jobs.enqueued)

            val withoutTrash = entryOnSecondVolume(canMove = false)
            val asks = DeleteEntriesResult.NeedsConfirmation(NoTrashReason.SomeStorage)
            assertEquals(asks, deleteEntries(entries + withoutTrash))
            assertEquals(1, jobs.enqueued.size)

            volumes.unmount(withoutTrash.volume)
            assertEquals(DeleteEntriesResult.Failed(FsError.VolumeUnavailable), deleteEntries(entries + withoutTrash))
        }

    @Test
    fun `a folder granted by hand says that it is why there is no Trash`() =
        runTest {
            val entry = entryOnSecondVolume(kind = Volume.Kind.GrantedFolder)

            assertEquals(
                DeleteEntriesResult.NeedsConfirmation(NoTrashReason.GrantedFolder),
                deleteEntries(listOf(entry)),
            )
            assertNothingQueued()
        }

    @Test
    fun `a confirmed delete is for good on a volume with Trash too`() =
        runTest {
            deleteEntries(entries, confirmed = true)
            assertEquals(listOf(JobRequest(JobKind.Delete, entries)), jobs.enqueued)
        }

    @Test
    fun `a pulled card is not taken for one without Trash`() =
        runTest {
            val entry = entryOnSecondVolume()
            volumes.unmount(entry.volume)

            val gone = DeleteEntriesResult.Failed(FsError.VolumeUnavailable)
            assertEquals(gone, deleteEntries(listOf(entry)))
            assertEquals(gone, deleteEntries(listOf(entry), confirmed = true))
            assertNothingQueued()
        }

    @Test
    fun `a volume the app cannot change refuses, confirmed or not`() =
        runTest {
            val readOnly = entryOnSecondVolume(access = Volume.Access.ReadOnly)
            assertEquals(DeleteEntriesResult.Failed(FsError.ReadOnly), deleteEntries(listOf(readOnly)))
            assertEquals(
                DeleteEntriesResult.Failed(FsError.ReadOnly),
                deleteEntries(listOf(readOnly), confirmed = true),
            )

            val ungranted = entryOnSecondVolume(access = Volume.Access.NeedsGrant)
            assertEquals(DeleteEntriesResult.Failed(FsError.AccessDenied), deleteEntries(listOf(ungranted)))
            assertNothingQueued()
        }

    @Test
    fun `entries a job uses, and no entries at all, queue nothing`() =
        runTest {
            jobs.refuseNext = true
            assertEquals(DeleteEntriesResult.InUse, deleteEntries(entries))
            assertEquals(DeleteEntriesResult.NothingSelected, deleteEntries(emptyList()))
            assertNothingQueued()
        }
}
