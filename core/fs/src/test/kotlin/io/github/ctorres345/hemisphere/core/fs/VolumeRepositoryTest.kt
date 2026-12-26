package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.Capabilities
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    fun `internal storage is listed as needing a grant until access is granted`() =
        runTest {
            val access = TestStorageAccess(StorageAccessState.Denied)
            val repo = repository(access)

            suspend fun listed() = repo.observeVolumes().first().map { it.id to it.access }

            val home = AppHomeVolume to Volume.Access.Ready
            assertEquals(listOf(PrimaryVolume to Volume.Access.NeedsGrant, home), listed())

            access.set(StorageAccessState.Granted)
            assertEquals(listOf(PrimaryVolume to Volume.Access.Ready, home), listed())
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

    private class Grants(
        val saf: SafVolumes = SafVolumes.None,
        val access: StorageAccess = GrantedAccess,
        val sdkInt: Int = 34,
    )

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
        source: VolumeSource,
        probe: VolumeProbe = FakeProbe(),
        store: VolumeStore = TestVolumeStore(),
        dispatcher: CoroutineDispatcher = UnconfinedTestDispatcher(testScheduler),
        grants: Grants = Grants(),
    ): VolumeRepository =
        DeviceVolumeRepository(
            base =
                appHomeVolumes(
                    appFilesDir = temp.newFolder("files"),
                    primaryRoot = File(temp.root, "storage").also { it.mkdirs() },
                    storageAccess = grants.access,
                    ioDispatcher = dispatcher,
                ),
            device = DeviceStorage(source, grants.access, probe, sdkInt = grants.sdkInt, saf = grants.saf),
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
    fun `only a card without a UUID is marked as matched by capacity`() =
        runTest {
            val source = FakeSource()
            val repo = device(source)

            source.volumes.value = listOf(card(uuid = null))
            assertTrue(
                repo
                    .observeVolumes()
                    .first()
                    .last()
                    .matchedByCapacity,
            )

            source.volumes.value = listOf(card(uuid = "1234-5678"))
            assertFalse(repo.observeVolumes().first().any { it.matchedByCapacity })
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
            val repo = device(source, dispatcher = StandardTestDispatcher(testScheduler))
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
            val repo = device(source)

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

    /** Grants the system honours, each served by a [SafProvider] on its own fake tree. */
    private class FakeSaf : SafVolumes {
        val persisted = mutableSetOf<String>()
        val stores = mutableMapOf<String, FakeDocumentStore>()

        override fun persisted(): Set<String> = persisted.toSet()

        @Suppress("InjectDispatcher") // the fake tree runs its calls inline, like the tests
        override fun provider(
            volume: VolumeId,
            grant: TreeGrant,
            limits: VolumeLimits,
            onAccessDenied: () -> Unit,
        ): FileSystemProvider {
            val store = stores.getOrPut(grant.uri) { FakeDocumentStore() }
            return SafProvider(
                volume,
                store,
                SafRoot(store.rootId, move = true),
                limits,
                kotlinx.coroutines.Dispatchers.Unconfined,
                onAccessDenied = onAccessDenied,
            )
        }

        /** Tree URIs whose folder is gone, as on an ejected card: the grant is still persisted. */
        val gone = mutableSetOf<String>()

        override fun rootName(grant: TreeGrant): String? = fallbackLabel(grant).takeIf { grant.uri !in gone }
    }

    private fun tree(id: String) =
        "content://$EXTERNAL_STORAGE_AUTHORITY/tree/" + id.replace(":", "%3A").replace("/", "%2F")

    @Test
    fun `a card that needs SAF is served through its root grant`() =
        runTest {
            val source = FakeSource()
            val probe = FakeProbe()
            val store = TestVolumeStore()
            val saf = FakeSaf()
            val access = TestStorageAccess(StorageAccessState.Denied)
            val repo = device(source, probe, store, grants = Grants(saf, access))
            val mounted = card("1234-ABCD")
            probe.unwritable += mounted.path!!
            source.volumes.value = listOf(mounted)
            val sd = VolumeId("1234-ABCD")

            assertEquals(
                Volume.Access.NeedsGrant,
                repo
                    .observeVolumes()
                    .first()
                    .single { it.id == sd }
                    .access,
            )

            saf.persisted += tree("1234-ABCD:")
            store.saveGrant(sd, TreeGrant(tree("1234-ABCD:")))
            val volume = repo.observeVolumes().first().single { it.id == sd }
            assertEquals(Volume.Access.Ready, volume.access)
            assertEquals(Capabilities(move = true, randomAccess = true), volume.capabilities)
            assertEquals(VolumeLimits.FAT32, volume.limits)
            val provider = (repo.providerFor(sd) as FsResult.Ok).value
            assertEquals("Games", (provider.createDirectory(FsPath.root(sd).child("Games")) as FsResult.Ok).value.name)
            // Picked while all-files access is denied, the card is where browsing starts.
            assertEquals(sd, repo.homeFolder().volume)
        }

    @Test
    fun `a grant of a subfolder saved for a card does not serve it as the card`() =
        runTest {
            val source = FakeSource()
            val probe = FakeProbe()
            val store = TestVolumeStore()
            val saf = FakeSaf()
            val repo = device(source, probe, store, grants = Grants(saf))
            val mounted = card("1234-ABCD")
            probe.unreadable += mounted.path!!
            saf.persisted += tree("1234-ABCD:Music")
            store.saveGrant(VolumeId("1234-ABCD"), TreeGrant(tree("1234-ABCD:Music")))

            source.volumes.value = listOf(mounted)

            assertEquals(
                Volume.Access.NeedsGrant,
                repo
                    .observeVolumes()
                    .first()
                    .single { it.id.value == "1234-ABCD" }
                    .access,
            )
        }

    @Test
    fun `a folder granted by hand is a volume of its own, and home while access is denied`() =
        runTest {
            val store = TestVolumeStore()
            val saf = FakeSaf()
            val access = TestStorageAccess(StorageAccessState.Denied)
            val repo = device(FakeSource(), store = store, grants = Grants(saf, access))
            val uri = tree("primary:Documents/Notes")
            val id = VolumeId(uri)
            assertEquals(FsPath.root(PrimaryVolume), repo.homeFolder())

            saf.persisted += uri
            store.saveGrant(id, TreeGrant(uri))

            val volume = repo.observeVolumes().first().single { it.id == id }
            assertEquals(
                Volume(
                    id,
                    "Notes",
                    Volume.Kind.GrantedFolder,
                    VolumeLimits.EXFAT,
                    Capabilities(move = true, randomAccess = true),
                    pickedFolder = FsPath.root(id, caseInsensitive = true),
                ),
                volume,
            )
            assertEquals(FsPath.root(id, caseInsensitive = true), repo.homeFolder())
            assertTrue(repo.providerFor(id) is FsResult.Ok)

            access.set(StorageAccessState.Granted)
            assertEquals(FsPath.root(PrimaryVolume), repo.homeFolder())
            // Internal storage now serves those files: the folder is left out, so they have one id.
            assertTrue(repo.observeVolumes().first().none { it.id == id })
        }

    @Test
    fun `a folder picked in a card that is readable without access is home, or the card's root once it is gone`() =
        runTest {
            val store = TestVolumeStore()
            val source = FakeSource()
            val mounted = card("1234-ABCD")
            val roms = File(mounted.path, "Games/ROMs").also { it.mkdirs() }
            source.volumes.value = listOf(card("9999-0000"), mounted)
            val repo =
                device(source, store = store, grants = Grants(access = TestStorageAccess(StorageAccessState.Denied)))
            val sd = VolumeId("1234-ABCD")

            suspend fun picked() =
                repo
                    .observeVolumes()
                    .first()
                    .single { it.id == sd }
                    .pickedFolder
            assertEquals(null, picked())

            store.saveGrant(sd, TreeGrant(tree("1234-ABCD:Games/ROMs")))
            val root = FsPath.root(sd, caseInsensitive = true)
            assertEquals(root.child("Games").child("ROMs"), picked())
            assertEquals(root.child("Games").child("ROMs"), repo.homeFolder())

            source.volumes.value = emptyList()
            roms.delete()
            source.volumes.value = listOf(mounted)
            assertEquals(root, repo.homeFolder())
        }

    @Test
    fun `a granted folder whose card was ejected needs a grant again and is not home`() =
        runTest {
            val store = TestVolumeStore()
            val saf = FakeSaf()
            val access = TestStorageAccess(StorageAccessState.Denied)
            val repo = device(FakeSource(), store = store, grants = Grants(saf, access))
            val uri = tree("1234-ABCD:Music")
            val id = VolumeId(uri)
            saf.persisted += uri
            saf.gone += uri
            store.saveGrant(id, TreeGrant(uri))

            val volume = repo.observeVolumes().first().single { it.id == id }
            assertEquals(Volume.Access.NeedsGrant, volume.access)
            assertEquals("Music", volume.label)
            assertEquals(FsPath.root(PrimaryVolume), repo.homeFolder())
            assertEquals(FsResult.Err(FsError.VolumeUnavailable), repo.providerFor(id))
        }

    @Test
    fun `a granted folder that is gone from a card still in asks for access`() =
        runTest {
            val store = TestVolumeStore()
            val saf = FakeSaf()
            val source = FakeSource()
            val probe = FakeProbe()
            val grants = Grants(saf, TestStorageAccess(StorageAccessState.Denied))
            val repo = device(source, probe, store, grants = grants)
            val mounted = card("1234-ABCD")
            probe.unreadable += mounted.path!!
            source.volumes.value = listOf(mounted)
            val uri = tree("1234-ABCD:Music")
            saf.persisted += uri
            saf.gone += uri
            store.saveGrant(VolumeId(uri), TreeGrant(uri))
            val found = mutableListOf<FsResult<FileSystemProvider>>()
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
                repo.observeVolumes().collect { found += repo.providerFor(VolumeId(uri)) }
            }
            assertEquals(FsResult.Err(FsError.VolumeUnavailable), found.last())

            testScheduler.advanceTimeBy(5_000)

            assertEquals(FsResult.Err(FsError.AccessDenied), found.last())
        }

    @Test
    fun `a granted folder that Android still finds for a moment after its card is out goes too`() =
        runTest {
            val store = TestVolumeStore()
            val saf = FakeSaf()
            val source = FakeSource()
            val probe = FakeProbe()
            val grants = Grants(saf, TestStorageAccess(StorageAccessState.Denied))
            val repo = device(source, probe, store, grants = grants)
            val mounted = card("1234-ABCD")
            probe.unreadable += mounted.path!!
            source.volumes.value = listOf(mounted)
            val uri = tree("1234-ABCD:Music")
            saf.persisted += uri
            store.saveGrant(VolumeId(uri), TreeGrant(uri))
            assertTrue(repo.providerFor(VolumeId(uri)) is FsResult.Ok)

            suspend fun away() =
                repo
                    .observeVolumes()
                    .first()
                    .single { it.id == VolumeId(uri) }
                    .away
            assertFalse(away())

            source.volumes.value = emptyList()
            assertFalse(away()) // it can still be read
            saf.gone += uri
            testScheduler.advanceTimeBy(5_000)

            assertEquals(FsResult.Err(FsError.VolumeUnavailable), repo.providerFor(VolumeId(uri)))
            assertTrue(away())
        }

    @Test
    fun `a granted folder that Android's storage provider serves only a moment after its card is in is found`() =
        runTest {
            val store = TestVolumeStore()
            val saf = FakeSaf()
            val source = FakeSource()
            val probe = FakeProbe()
            val grants = Grants(saf, TestStorageAccess(StorageAccessState.Denied))
            val repo = device(source, probe, store, grants = grants)
            val mounted = card("1234-ABCD")
            probe.unreadable += mounted.path!!
            val uri = tree("1234-ABCD:Music")
            saf.persisted += uri
            saf.gone += uri
            store.saveGrant(VolumeId(uri), TreeGrant(uri))

            source.volumes.value = listOf(mounted)
            saf.gone -= uri
            testScheduler.advanceTimeBy(5_000)

            assertTrue(repo.providerFor(VolumeId(uri)) is FsResult.Ok)
        }

    @Test
    fun `on Android 10 a readable card is read by path, read-only until its root grant arrives`() =
        runTest {
            val source = FakeSource()
            val store = TestVolumeStore()
            val saf = FakeSaf()
            val repo = device(source, store = store, grants = Grants(saf, sdkInt = 29))
            val mounted = card("1234-ABCD")
            File(mounted.path, "song.mp3").writeText("la")
            source.volumes.value = listOf(mounted)
            val sd = VolumeId("1234-ABCD")
            val music = FsPath.root(sd, caseInsensitive = true)

            val readOnly = repo.observeVolumes().first().single { it.id == sd }
            assertEquals(Volume.Access.ReadOnly, readOnly.access)
            assertEquals(Capabilities(randomAccess = true), readOnly.capabilities)
            val byPath = (repo.providerFor(sd) as FsResult.Ok).value
            assertEquals("song.mp3", (byPath.stat(music.child("song.mp3")) as FsResult.Ok).value.name)
            assertEquals(FsResult.Err(FsError.ReadOnly), byPath.createDirectory(music.child("Games")))

            saf.persisted += tree("1234-ABCD:")
            store.saveGrant(sd, TreeGrant(tree("1234-ABCD:")))
            val granted = repo.observeVolumes().first().single { it.id == sd }
            assertEquals(Volume.Access.Ready, granted.access)
            assertEquals(Capabilities(move = true, randomAccess = true), granted.capabilities)
            val writable = (repo.providerFor(sd) as FsResult.Ok).value
            assertEquals("Games", (writable.createDirectory(music.child("Games")) as FsResult.Ok).value.name)
            assertEquals("song.mp3", (writable.stat(music.child("song.mp3")) as FsResult.Ok).value.name)
        }

    @Test
    fun `on Android 10 a grant of a subfolder leaves the card read-only`() =
        runTest {
            val source = FakeSource()
            val store = TestVolumeStore()
            val saf = FakeSaf()
            val repo = device(source, store = store, grants = Grants(saf, sdkInt = 29))
            source.volumes.value = listOf(card("1234-ABCD"))
            val sd = VolumeId("1234-ABCD")
            saf.persisted += tree("1234-ABCD:Music")
            store.saveGrant(sd, TreeGrant(tree("1234-ABCD:Music")))

            assertEquals(
                Volume.Access.ReadOnly,
                repo
                    .observeVolumes()
                    .first()
                    .single { it.id == sd }
                    .access,
            )
        }

    @Test
    fun `a revoked grant turns its volume back to NeedsGrant`() =
        runTest {
            val store = TestVolumeStore()
            val saf = FakeSaf()
            // Denied, so internal storage does not already serve the folder.
            val access = TestStorageAccess(StorageAccessState.Denied)
            val repo = device(FakeSource(), store = store, grants = Grants(saf, access))
            val uri = tree("primary:Documents")
            val id = VolumeId(uri)
            saf.persisted += uri
            store.saveGrant(id, TreeGrant(uri))
            val provider = (repo.providerFor(id) as FsResult.Ok).value

            // The user takes the grant back in the system settings: the next call meets SecurityException.
            saf.persisted -= uri
            saf.stores.getValue(uri).revoked = true
            assertEquals(FsResult.Err(FsError.AccessDenied), provider.stat(FsPath.root(id)))

            assertEquals(
                Volume.Access.NeedsGrant,
                repo
                    .observeVolumes()
                    .first()
                    .single { it.id == id }
                    .access,
            )
            assertEquals(FsResult.Err(FsError.AccessDenied), repo.providerFor(id))
        }
}
