package io.github.ctorres345.hemisphere.core.fs

import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.model.VolumeId
import io.github.ctorres345.hemisphere.core.model.VolumeLimits
import io.github.ctorres345.hemisphere.core.model.root
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Where a picked SAF tree goes (architecture §3, "Volume-root grant" and "Overlapping volumes"). */
class VolumeOverlapTest {
    private val card = VolumeId("1234-ABCD")
    private val cardRoot = KnownRoot(card, storage("1234-ABCD:"), readable = false, removable = true)
    private val readableCard = cardRoot.copy(readable = true)
    private val primary = KnownRoot(PrimaryVolume, storage("primary:"), readable = true)

    private fun storage(id: String) = TreeRef(EXTERNAL_STORAGE_AUTHORITY, id)

    private fun folder(id: String) =
        KnownRoot(
            VolumeId("content://$EXTERNAL_STORAGE_AUTHORITY/tree/$id"),
            storage(id),
            readable = true,
            grantedFolder = true,
        )

    @Test
    fun `a subfolder grant inside a readable volume extends that volume instead of adding one`() {
        assertEquals(GrantPlacement.Inside(card), placeGrant(storage("1234-ABCD:Music"), listOf(readableCard)))
        assertEquals(GrantPlacement.Inside(PrimaryVolume), placeGrant(storage("primary:Download/x"), listOf(primary)))
    }

    @Test
    fun `a subfolder grant inside a granted folder extends it, and the same folder again adds nothing`() {
        val music = folder("1234-ABCD:Music")

        assertEquals(GrantPlacement.Inside(music.volume), placeGrant(storage("1234-ABCD:Music/Albums"), listOf(music)))
        assertEquals(GrantPlacement.Inside(music.volume), placeGrant(storage("1234-ABCD:Music"), listOf(music)))
    }

    @Test
    fun `the root of a removable volume is its volume-root grant, even while it cannot be read`() {
        assertEquals(GrantPlacement.VolumeRoot(card), placeGrant(storage("1234-ABCD:"), listOf(cardRoot)))
        assertEquals(GrantPlacement.VolumeRoot(card), placeGrant(storage("1234-abcd:"), listOf(cardRoot)))
    }

    @Test
    fun `the root of a card replaces the folders granted by hand inside it`() {
        val music = folder("1234-ABCD:Music")
        val other = folder("5678-0000:Music")

        assertEquals(
            GrantPlacement.VolumeRoot(card, replaces = listOf(music.volume)),
            placeGrant(storage("1234-ABCD:"), listOf(cardRoot, music, other)),
        )
    }

    @Test
    fun `a revoked folder picked again is placed anew, not extended`() {
        val music = folder("1234-ABCD:Music").copy(readable = false)

        assertEquals(
            GrantPlacement.Own(replaces = listOf(music.volume)),
            placeGrant(storage("1234-ABCD:Music"), listOf(music)),
        )
        assertEquals(GrantPlacement.Own(), placeGrant(storage("1234-ABCD:Music/A"), listOf(music)))
    }

    @Test
    fun `a subfolder of a volume the app cannot read becomes its own volume`() {
        assertEquals(GrantPlacement.Own(), placeGrant(storage("1234-ABCD:Music"), listOf(cardRoot)))
        // Internal storage is not listed while all-files access is denied: a folder there stands alone.
        assertEquals(GrantPlacement.Own(), placeGrant(storage("primary:Documents"), emptyList()))
    }

    @Test
    fun `the root of internal storage is never a volume-root grant`() {
        assertEquals(GrantPlacement.Inside(PrimaryVolume), placeGrant(storage("primary:"), listOf(primary)))
        assertEquals(GrantPlacement.Own(), placeGrant(storage("primary:"), listOf(primary.copy(readable = false))))
    }

    @Test
    fun `a sibling that only shares a prefix is not inside`() {
        val foo = folder("1234-ABCD:Foo")

        assertEquals(GrantPlacement.Own(), placeGrant(storage("1234-ABCD:Foobar"), listOf(foo)))
        assertEquals(GrantPlacement.Own(), placeGrant(storage("5678-0000:Foo/x"), listOf(foo)))
    }

    @Test
    fun `a parent granted after its children replaces them`() {
        val a = folder("1234-ABCD:Music/A")
        val b = folder("1234-ABCD:Music/B")
        val other = folder("1234-ABCD:Photos")

        assertEquals(
            GrantPlacement.Own(replaces = listOf(a.volume, b.volume)),
            placeGrant(storage("1234-ABCD:Music"), listOf(a, b, other)),
        )
    }

    @Test
    fun `paths compare without case, as FAT and emulated storage do`() {
        val music = folder("1234-ABCD:Music")

        assertEquals(GrantPlacement.Inside(music.volume), placeGrant(storage("1234-ABCD:MUSIC/x"), listOf(music)))
    }

    @Test
    fun `for another provider only the same tree counts as inside`() {
        val drive =
            KnownRoot(VolumeId("drive"), TreeRef("com.example.docs", "folder:1"), readable = true, grantedFolder = true)

        assertEquals(
            GrantPlacement.Inside(drive.volume),
            placeGrant(TreeRef("com.example.docs", "folder:1"), listOf(drive)),
        )
        assertEquals(GrantPlacement.Own(), placeGrant(TreeRef("com.example.docs", "folder:1/x"), listOf(drive)))
    }

    @Test
    fun `tree URIs are read with their encoded document id`() {
        val tree = TreeRef.parse("content://$EXTERNAL_STORAGE_AUTHORITY/tree/1234-ABCD%3AMusic%2FA%20B")

        assertEquals(storage("1234-ABCD:Music/A B"), tree)
        assertEquals("1234-ABCD", tree?.storageVolume)
        assertEquals("Music/A B", tree?.storagePath)
        assertNull(TreeRef.parse("content://x/document/abc"))
        assertNull(TreeRef.parse("content://x/tree/%zz"))
        assertNull(TreeRef("com.example.docs", "a:b").storageVolume)
    }

    @Test
    fun `a path in a folder granted by hand is found on its storage once that can be read`() {
        val internal = Volume(PrimaryVolume, "Internal storage", Volume.Kind.Internal, VolumeLimits.EXFAT)
        val sdCard = Volume(card, "SD card", Volume.Kind.SdCard)
        val uri = "content://$EXTERNAL_STORAGE_AUTHORITY/tree/primary%3ADocuments%2FNotes"
        val granted = Volume(VolumeId(uri), "Notes", Volume.Kind.GrantedFolder)
        val saved = granted.root().child("2026")

        assertEquals(saved, listOf(internal, sdCard, granted).locate(saved))
        assertEquals(
            internal
                .root()
                .child("Documents")
                .child("Notes")
                .child("2026"),
            listOf(sdCard, internal).locate(saved),
        )
        assertEquals(saved, listOf(sdCard).locate(saved))
    }

    @Test
    fun `a path in a folder granted by hand is not looked for on a storage the app cannot read`() {
        val locked =
            Volume(PrimaryVolume, "Internal storage", Volume.Kind.Internal, access = Volume.Access.NeedsGrant)
        val inner = VolumeId("content://$EXTERNAL_STORAGE_AUTHORITY/tree/primary%3ADocuments%2FNotes")
        val outer = VolumeId("content://$EXTERNAL_STORAGE_AUTHORITY/tree/primary%3ADocuments")
        val documents = Volume(outer, "Documents", Volume.Kind.GrantedFolder)
        val saved = FsPath.root(inner).child("2026")

        assertEquals(documents.root().child("Notes").child("2026"), listOf(locked, documents).locate(saved))
        assertEquals(saved, listOf(locked).locate(saved))
    }

    @Test
    fun `a path of a card is written as the card has it now, and kept while the card is out`() {
        val saved = FsPath.root(card).child("ROMs")
        val sdCard = Volume(card, "SD card", Volume.Kind.SdCard, VolumeLimits.EXFAT)

        assertEquals(sdCard.root().child("ROMs"), listOf(sdCard).locate(saved))
        assertEquals(saved, emptyList<Volume>().locate(saved))
    }
}
