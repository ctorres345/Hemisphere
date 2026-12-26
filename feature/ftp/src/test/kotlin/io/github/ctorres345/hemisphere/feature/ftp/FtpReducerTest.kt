package io.github.ctorres345.hemisphere.feature.ftp

import io.github.ctorres345.hemisphere.core.domain.ftp.FtpSharing
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.Listing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class FtpReducerTest {
    private val on = FtpSharing(FtpServerState.On("192.168.1.20", 2121), hasNetwork = true)
    private val off = on.copy(server = FtpServerState.Off(FtpOffReason.NetworkGone))
    private val root = FsPath.root(FakeVolumeRepository.TEST_VOLUME)

    @Test
    fun `the password shows once it is read, and goes when the server stops`() {
        val asked = reduce(FtpUiState(sharing = on), FtpResult.PasswordShown(true))
        assertEquals(ShownPassword(null), asked.password)
        val read = reduce(asked, FtpResult.PasswordRead("secret"))
        assertEquals("secret", read.password?.text)

        assertNull(reduce(read, FtpResult.SharingChanged(off)).password)
        assertNull(reduce(read, FtpResult.PasswordShown(false)).password)
    }

    @Test
    fun `a password read after it was hidden again stays hidden`() {
        assertNull(reduce(FtpUiState(sharing = on), FtpResult.PasswordRead("secret")).password)
        assertNull(reduce(FtpUiState(sharing = off), FtpResult.PasswordShown(true)).password)
    }

    @Test
    fun `the password is in no text of the state`() {
        val state = FtpUiState(password = ShownPassword("secret"), copying = PasswordCopy("secret"))
        assertFalse("secret" in "$state ${FtpResult.PasswordRead("secret")}")
    }

    @Test
    fun `the picker takes the listing of the folder it shows only`() {
        val listing =
            Listing(listOf(Entry("ROMs", Entry.Kind.Folder), Entry("a.txt", Entry.Kind.File)), complete = true)
        val open = reduce(FtpUiState(), FtpResult.PickerOpened(root))

        assertEquals(listOf("ROMs"), reduce(open, FtpResult.FolderRead(root, listing)).picker?.folders?.map { it.name })
        assertEquals(open, reduce(open, FtpResult.FolderRead(root.child("other"), listing)))
        assertNull(reduce(FtpUiState(), FtpResult.FolderRead(root, listing)).picker)
    }

    @Test
    fun `the picker knows the folder the user came back from, not one they went into`() {
        val inside = reduce(FtpUiState(), FtpResult.PickerOpened(root.child("ROMs")))
        assertNull(inside.picker?.cameFrom)

        val above = reduce(inside, FtpResult.PickerOpened(root))
        assertEquals("ROMs", above.picker?.cameFrom)
        assertNull(reduce(above, FtpResult.PickerOpened(root.child("ROMs"))).picker?.cameFrom)
        assertNull(reduce(above, FtpResult.PickerOpened(null)).picker?.cameFrom)
    }

    @Test
    fun `a message is cleared by its own number`() {
        val first = reduce(FtpUiState(), FtpResult.Told(FtpMessage.Kind.NotSaved))
        val second = reduce(first, FtpResult.Told(FtpMessage.Kind.NotSaved))

        assertEquals(second, reduce(second, FtpResult.MessageCleared(1)))
        assertNull(reduce(second, FtpResult.MessageCleared(2)).message)
    }
}
