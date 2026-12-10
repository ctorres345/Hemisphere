package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.StorageAccessState
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class VolumeRepositoryTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun TestScope.repository(access: StorageAccess): VolumeRepository =
        appHomeVolumes(
            appFilesDir = temp.newFolder("files"),
            primaryRoot = File(temp.root, "storage").also { it.mkdirs() },
            storageAccess = access,
            ioDispatcher = StandardTestDispatcher(testScheduler),
        )

    @Test
    fun `home is the root of the primary volume`() =
        runTest {
            val repo = repository(TestStorageAccess(StorageAccessState.Granted))

            assertEquals(FsPath.root(VolumeId("primary")), repo.homeFolder())
        }

    @Test
    fun `once granted the primary volume lists the storage root`() =
        runTest {
            val repo = repository(TestStorageAccess(StorageAccessState.Granted))
            File(temp.root, "storage/Download").mkdirs()

            val provider = (repo.providerFor(PrimaryVolume) as FsResult.Ok).value
            val names =
                provider
                    .list(repo.homeFolder())
                    .toList()
                    .filterIsInstance<FsResult.Ok<List<Entry>>>()
                    .flatMap { it.value }
                    .map { it.name }

            assertEquals(listOf("Download"), names)
        }

    @Test
    fun `the primary volume is closed until access is granted, then opens`() =
        runTest {
            val access = TestStorageAccess(StorageAccessState.Denied)
            val repo = repository(access)

            assertEquals(FsResult.Err(FsError.AccessDenied), repo.providerFor(PrimaryVolume))

            access.set(StorageAccessState.NeedsSettings)
            assertEquals(FsResult.Err(FsError.AccessDenied), repo.providerFor(PrimaryVolume))

            access.set(StorageAccessState.Granted)
            assert(repo.providerFor(PrimaryVolume) is FsResult.Ok)
        }

    @Test
    fun `an unknown volume is unavailable`() =
        runTest {
            val repo = repository(TestStorageAccess(StorageAccessState.Granted))

            assertEquals(FsResult.Err(FsError.VolumeUnavailable), repo.providerFor(VolumeId("sd")))
        }

    @Test
    fun `observeVolumes lists app files, and internal storage once access is granted`() =
        runTest {
            val access = TestStorageAccess(StorageAccessState.Denied)
            val repo = repository(access)

            assertEquals(listOf(AppHomeVolume), repo.observeVolumes().first().map { it.id })

            access.set(StorageAccessState.Granted)
            assertEquals(listOf(PrimaryVolume, AppHomeVolume), repo.observeVolumes().first().map { it.id })
        }

    @Test
    fun `limitsFor knows the app's volumes and nothing else`() =
        runTest {
            val repo = repository(TestStorageAccess(StorageAccessState.Granted))

            assertEquals(FsResult.Ok(VolumeLimits.NONE), repo.limitsFor(PrimaryVolume))
            assertEquals(FsResult.Ok(VolumeLimits.NONE), repo.limitsFor(AppHomeVolume))
            assertEquals(FsResult.Err(FsError.VolumeUnavailable), repo.limitsFor(VolumeId("sd")))
        }

    private class FakeSource : VolumeSource {
        val volumes = MutableStateFlow<List<MountedVolume>>(emptyList())

        override fun mounted(): Flow<List<MountedVolume>> = volumes
    }

    private class FakeProbe : VolumeProbe {
        val unreadable = mutableSetOf<File>()
        val unwritable = mutableSetOf<File>()

        override fun readable(root: File) = root !in unreadable

        override fun writable(root: File) = root !in unwritable
    }

    private fun card(
        uuid: String?,
        fileSystem: String? = "vfat",
        label: String = "SD card",
    ) = MountedVolume(
        uuid = uuid,
        label = label,
        kind = Volume.Kind.SdCard,
        path = File(temp.root, "card-${uuid ?: label}").also { it.mkdirs() },
        fileSystem = fileSystem,
        capacityBytes = 32_000_000_000L,
    )

    private fun TestScope.device(
        source: FakeSource,
        probe: VolumeProbe = FakeProbe(),
        store: VolumeStore = TestVolumeStore(),
        sourceOverride: VolumeSource = source,
        dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(testScheduler),
    ): VolumeRepository =
        DeviceVolumeRepository(
            base =
                appHomeVolumes(
                    appFilesDir = temp.newFolder("files"),
                    primaryRoot = File(temp.root, "storage").also { it.mkdirs() },
                    storageAccess = GrantedAccess,
                    ioDispatcher = dispatcher,
                ),
            device = DeviceStorage(sourceOverride, GrantedAccess, probe, sdkInt = 34),
            volumeStore = store,
            ioDispatcher = dispatcher,
            scope = backgroundScope,
        )

    @Test
    fun `mount and unmount emit new lists with stable ids`() =
        runTest {
            val source = FakeSource()
            val repo = device(source)
            val emissions = mutableListOf<List<VolumeId>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                repo.observeVolumes().collect { list -> emissions += list.map { it.id } }
            }
            val sd = VolumeId("1234-ABCD")

            source.volumes.value = listOf(card("1234-ABCD"))
            source.volumes.value = emptyList()
            source.volumes.value = listOf(card("1234-ABCD"))

            val base = listOf(PrimaryVolume, AppHomeVolume)
            assertEquals(listOf(base, base + sd, base, base + sd), emissions)
        }

    @Test
    fun `a mounted card is served by its own provider and goes unavailable when removed`() =
        runTest {
            val source = FakeSource()
            val repo = device(source)
            val sd = VolumeId("1234-ABCD")
            val mounted = card("1234-ABCD")
            File(mounted.path, "Games").mkdirs()

            source.volumes.value = listOf(mounted)
            val provider = (repo.providerFor(sd) as FsResult.Ok).value
            val names =
                provider
                    .list(FsPath.root(sd))
                    .toList()
                    .filterIsInstance<FsResult.Ok<List<Entry>>>()
                    .flatMap { it.value }
                    .map { it.name }
            assertEquals(listOf("Games"), names)
            assertEquals(FsResult.Ok(VolumeLimits.FAT32), repo.limitsFor(sd))

            source.volumes.value = emptyList()
            assertEquals(FsResult.Err(FsError.VolumeUnavailable), repo.providerFor(sd))
            assertEquals(FsResult.Err(FsError.VolumeUnavailable), repo.limitsFor(sd))
            assertEquals(FsPath.root(PrimaryVolume), repo.homeFolder())
        }

    @Test
    fun `a card whose path is readable but not writable needs a grant`() =
        runTest {
            val source = FakeSource()
            val probe = FakeProbe()
            val repo = device(source, probe)
            val mounted = card("1234-ABCD")
            probe.unwritable += mounted.path!!

            source.volumes.value = listOf(mounted)

            val volume = repo.observeVolumes().first().single { it.id == VolumeId("1234-ABCD") }
            assertEquals(Volume.Access.NeedsGrant, volume.access)
            assertEquals(FsResult.Err(FsError.AccessDenied), repo.providerFor(volume.id))
        }

    @Test
    fun `a card without a UUID keeps its saved id across mounts and a language change`() =
        runTest {
            val source = FakeSource()
            val store = TestVolumeStore()
            val repo = device(source, store = store)

            source.volumes.value = listOf(card(uuid = null, label = "Old card"))
            val first =
                repo
                    .observeVolumes()
                    .first()
                    .last()
                    .id
            source.volumes.value = emptyList()
            // The system translates the description of a volume with no label.
            source.volumes.value = listOf(card(uuid = null, label = "Tarjeta SD"))
            val second =
                repo
                    .observeVolumes()
                    .first()
                    .last()
                    .id

            assertEquals(VolumeId("saved-1"), first)
            assertEquals(first, second)
            assertEquals(1, store.removables.size)
        }

    @Test
    fun `limits follow the card's file system`() =
        runTest {
            val source = FakeSource()
            val repo = device(source)

            source.volumes.value =
                listOf(card("AAAA-0001", "vfat"), card("AAAA-0002", "exfat"), card("AAAA-0003", null))

            assertEquals(FsResult.Ok(VolumeLimits.FAT32), repo.limitsFor(VolumeId("AAAA-0001")))
            assertEquals(FsResult.Ok(VolumeLimits.EXFAT), repo.limitsFor(VolumeId("AAAA-0002")))
            assertEquals(FsResult.Ok(VolumeLimits.NONE), repo.limitsFor(VolumeId("AAAA-0003")))
            assertEquals(FsResult.Ok(VolumeLimits.NONE), repo.limitsFor(PrimaryVolume))
        }

    @Test
    fun `awaitVolume waits for the first list, so a card is not unavailable at cold start`() =
        runTest {
            val first = CompletableDeferred<List<MountedVolume>>()
            val source = VolumeSource { flow { emit(first.await()) } }
            // Resolving waits for the scheduler, so a no-op await would return before the card is known.
            val repo = device(FakeSource(), sourceOverride = source, dispatcher = StandardTestDispatcher(testScheduler))
            val sd = VolumeId("1234-ABCD")
            repo.awaitVolume(PrimaryVolume) // internal storage never waits for removable volumes
            val waiting = async { repo.awaitVolume(sd) }
            runCurrent()

            assertEquals(false, waiting.isCompleted)
            assertEquals(FsResult.Err(FsError.VolumeUnavailable), repo.providerFor(sd))
            first.complete(listOf(card("1234-ABCD")))
            waiting.await()

            assert(repo.providerFor(sd) is FsResult.Ok)
        }

    @Test
    fun `two identical drives without a UUID get two ids, the same ones on the next mount`() =
        runTest {
            val source = FakeSource()
            val store = TestVolumeStore()
            val repo = device(source, store = store)
            val drives = listOf(card(uuid = null, label = "USB drive A"), card(uuid = null, label = "USB drive B"))

            suspend fun ids() =
                repo.observeVolumes().first().map { it.id }.filterNot {
                    it == PrimaryVolume ||
                        it == AppHomeVolume
                }

            source.volumes.value = drives
            val first = ids()
            source.volumes.value = emptyList()
            source.volumes.value = drives
            val second = ids()

            assertEquals(listOf(VolumeId("saved-1"), VolumeId("saved-2")), first)
            assertEquals(first, second)
            assertEquals(2, store.removables.size)
        }

    @Test
    fun `a volume the store fails on is left out and the others are still listed`() =
        runTest {
            val source = FakeSource()
            val store =
                object : VolumeStore by TestVolumeStore() {
                    override suspend fun findOrCreateRemovableId(
                        label: String,
                        capacityBytes: Long,
                    ): RemovableMatch = error("database is locked")
                }
            val repo = device(source, store = store)

            source.volumes.value = listOf(card(uuid = null, label = "Broken"), card("1234-ABCD"))

            assertEquals(
                VolumeId("1234-ABCD"),
                repo
                    .observeVolumes()
                    .first()
                    .last()
                    .id,
            )
        }

    @Test
    fun `a failing volume list shows no cards and is read again`() =
        runTest {
            var calls = 0
            val source =
                VolumeSource {
                    flow {
                        calls++
                        check(calls > 1) { "StorageManager died" }
                        emit(listOf(card("1234-ABCD")))
                    }
                }
            val repo = device(FakeSource(), sourceOverride = source)

            repo.awaitVolume(VolumeId("1234-ABCD"))
            advanceTimeBy(1_500)

            assertEquals(2, calls)
            assert(repo.providerFor(VolumeId("1234-ABCD")) is FsResult.Ok)
        }

    @Test
    fun `the file probe sees a read-only root as readable but not writable, and leaves no file`() {
        val root = temp.newFolder("read-only")
        // Root ignores file permissions, so the check only means something for other users.
        assumeTrue(root.setWritable(false) && !root.canWrite())
        try {
            assertEquals(true, FileVolumeProbe.readable(root))
            assertEquals(false, FileVolumeProbe.writable(root))
        } finally {
            root.setWritable(true)
        }
        assertEquals(emptyList<String>(), root.list()!!.toList())

        val writable = temp.newFolder("writable")
        assertEquals(true, FileVolumeProbe.writable(writable))
        assertEquals(emptyList<String>(), writable.list()!!.toList())
        assertEquals(false, FileVolumeProbe.readable(File(temp.root, "missing")))
    }

    @Test
    fun `a mounted drive keeps its id when an identical one is listed before it`() =
        runTest {
            val source = FakeSource()
            val repo = device(source)
            val a = card(uuid = null, label = "USB drive A")
            val b = card(uuid = null, label = "USB drive B")

            suspend fun idOf(drive: MountedVolume) =
                repo
                    .observeVolumes()
                    .first()
                    .single { it.label == drive.label }
                    .id

            source.volumes.value = listOf(a)
            val before = idOf(a)
            source.volumes.value = listOf(b, a)

            assertEquals(before, idOf(a))
            assertEquals(false, idOf(b) == before)
        }
}
