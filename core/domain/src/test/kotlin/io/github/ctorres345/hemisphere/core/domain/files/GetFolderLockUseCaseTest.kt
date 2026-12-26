package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.fs.LockedFolders
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.insideArchive
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class) // runCurrent
class GetFolderLockUseCaseTest {
    private val volumes = FakeVolumeRepository()
    private val root = volumes.homeFolder()
    private val android = root.child("Android")

    @Test
    fun `on Android 11 and up Android data and obb are locked, in any case`() =
        runTest {
            val lock = GetFolderLockUseCase(LockedFolders(sdkInt = 30), volumes)

            assertTrue(lock(android.child("data")).locked)
            assertTrue(lock(android.child("OBB")).locked)
            assertTrue(lock(android).isChildLocked("Data"))
            assertFalse(lock(android).isChildLocked("media"))
            assertFalse(lock(android.child("media")).locked)
        }

    @Test
    fun `below Android 11 nothing is locked`() =
        runTest {
            val lock = GetFolderLockUseCase(LockedFolders(sdkInt = 29), volumes)

            assertEquals(FolderLock.NONE, lock(android.child("data")))
            assertEquals(FolderLock.NONE, lock(android))
        }

    @Test
    fun `only the folders at the volume root count`() =
        runTest {
            val lock = GetFolderLockUseCase(LockedFolders(sdkInt = 34), volumes)

            assertFalse(lock(root.child("Games").child("Android").child("data")).locked)
            assertEquals(emptySet<String>(), lock(root.child("Games").child("Android")).lockedChildren)
            assertEquals(FolderLock.NONE, lock(root))
        }

    @Test
    fun `at start the lock of a folder granted by hand waits until its volume is known`() =
        runTest {
            val granted = VolumeId("content://com.android.externalstorage.documents/tree/1234-ABCD%3AGames")
            val cardsKnown = volumes.startWithoutCards()
            val lock = GetFolderLockUseCase(LockedFolders(sdkInt = 30), volumes)
            val data = FsPath.root(granted).child("Android").child("data")
            val locked = async { lock(data).locked }
            runCurrent()

            volumes.mount(Volume(granted, "Games", Volume.Kind.GrantedFolder), InMemoryProvider())
            cardsKnown.complete(Unit)

            assertFalse(locked.await())
        }

    @Test
    fun `a folder granted by hand never locks its own Android data`() =
        runTest {
            val granted = VolumeId("content://com.android.externalstorage.documents/tree/primary%3ADownload%2FGames")
            volumes.mount(Volume(granted, "Games", Volume.Kind.GrantedFolder), InMemoryProvider())
            val lock = GetFolderLockUseCase(LockedFolders(sdkInt = 30), volumes)
            val grantedAndroid = FsPath.root(granted).child("Android")

            assertFalse(lock(grantedAndroid.child("data")).locked)
            assertEquals(FolderLock.NONE, lock(grantedAndroid))
        }

    @Test
    fun `nothing inside an archive is locked`() =
        runTest {
            val lock = GetFolderLockUseCase(LockedFolders(sdkInt = 34), volumes)
            val inside = root.child("backup.zip").insideArchive().child("Android")

            assertEquals(FolderLock.NONE, lock(inside))
            assertEquals(FolderLock.NONE, lock(inside.child("data")))
        }
}
