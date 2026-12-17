package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Android/data and Android/obb lock only at a real storage root, by the volume's kind (HEM-72). */
class LockedFoldersTest {
    private val api30 = LockedFolders(sdkInt = 30)

    private fun volume(
        id: String,
        kind: Volume.Kind,
    ) = Volume(VolumeId(id), id, kind)

    private val internal = volume(PrimaryVolume.value, Volume.Kind.Internal)
    private val sdCard = volume("1A2B-3C4D", Volume.Kind.SdCard)
    private val usb = volume("5E6F-7A8B", Volume.Kind.Usb)
    private val grantedFolder =
        volume(
            "content://com.android.externalstorage.documents/tree/primary%3ADownload%2FGames",
            Volume.Kind.GrantedFolder,
        )
    private val appHome = volume(AppHomeVolume.value, Volume.Kind.Internal)

    private fun data(on: Volume): FsPath = FsPath.root(on.id).child("Android").child("data")

    private fun android(on: Volume): FsPath = FsPath.root(on.id).child("Android")

    @Test
    fun `at internal storage and removable roots Android data and obb are locked`() {
        for (root in listOf(internal, sdCard, usb)) {
            assertTrue(root.kind.name, api30.isLocked(data(root), root))
            assertTrue(root.kind.name, api30.isLocked(android(root).child("OBB"), root))
            assertEquals(root.kind.name, setOf("data", "obb"), api30.lockedChildren(android(root), root))
        }
    }

    @Test
    fun `inside a folder granted by hand Android data is not locked`() {
        assertFalse(api30.isLocked(data(grantedFolder), grantedFolder))
        assertEquals(emptySet<String>(), api30.lockedChildren(android(grantedFolder), grantedFolder))
    }

    @Test
    fun `a whole storage volume granted by hand is a root`() {
        val cardTree =
            volume("content://com.android.externalstorage.documents/tree/1A2B-3C4D%3A", Volume.Kind.GrantedFolder)

        assertTrue(api30.isLocked(data(cardTree), cardTree))
    }

    @Test
    fun `the app's own folder is not a storage root`() {
        assertFalse(api30.isLocked(data(appHome), appHome))
    }

    @Test
    fun `an unknown volume counts as a root, so a real root is never listed by mistake`() {
        assertTrue(api30.isLocked(data(sdCard), null))
    }

    @Test
    fun `deeper Android folders and other names are never locked`() {
        assertFalse(
            api30.isLocked(
                FsPath
                    .root(internal.id)
                    .child("Games")
                    .child("Android")
                    .child("data"),
                internal,
            ),
        )
        assertFalse(api30.isLocked(android(internal).child("media"), internal))
        assertFalse(api30.mayLock(FsPath.root(internal.id).child("Games")))
        assertTrue(api30.mayLock(data(internal)))
    }

    @Test
    fun `below Android 11 nothing is locked`() {
        val api29 = LockedFolders(sdkInt = 29)
        assertFalse(api29.isLocked(data(internal), internal))
        assertFalse(api29.mayLock(data(internal)))
    }
}
