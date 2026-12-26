package io.github.ctorres345.hemisphere.core.data.user

import androidx.room.Room
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.ProviderRef
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BookmarkRepositoryTest {
    private var db = open()
    private val repo get() = RoomBookmarkRepository(db.bookmarks())

    private val internal = FsPath.root(VolumeId("primary"))
    private val music = internal.child("Music")

    /** An SD card through SAF: names ignore case, and paths key by their document id. */
    private val card = FsPath.root(VolumeId("sd"), caseInsensitive = true, idAddressed = true)

    private fun open() =
        Room.databaseBuilder(RuntimeEnvironment.getApplication(), UserDatabase::class.java, "bookmarks.db").build()

    private suspend fun names() = repo.observe().first().map { it.name }

    @After
    fun tearDown() = db.close()

    @Test
    fun `bookmarks are kept after a restart, in the order they were added`() =
        runBlocking {
            assertTrue(repo.add(music, "Music"))
            assertTrue(repo.add(card.child("ROMs"), "ROMs"))
            assertTrue(repo.add(internal.child("Art"), "Art"))
            val before = repo.observe().first()

            db.close()
            db = open()

            assertEquals(before, repo.observe().first())
            assertEquals(listOf("Music", "ROMs", "Art"), names())
            assertEquals(listOf(music, card.child("ROMs"), internal.child("Art")), before.map { it.folder })
        }

    @Test
    fun `adding a folder again keeps the one bookmark, with the name the user gave it`() =
        runBlocking {
            repo.add(music, "Music")
            repo.rename(
                repo
                    .observe()
                    .first()
                    .single()
                    .id,
                "Songs",
            )

            assertFalse(repo.add(music, "Music"))

            assertEquals(listOf("Songs"), names())
        }

    @Test
    fun `a folder of a card is the same one under another ref, and in other letters`() =
        runBlocking {
            assertTrue(repo.add(card.child("ROMs", ProviderRef("doc-1")), "ROMs"))

            assertFalse(repo.add(card.child("ROMs", ProviderRef("doc-2")), "ROMs"))
            assertFalse(repo.add(card.child("roms"), "roms"))
            assertTrue(repo.add(internal.child("ROMs"), "ROMs"))

            val saved = repo.observe().first()
            assertEquals(2, saved.size)
            assertNull(saved.first().folder.ref)
        }

    @Test
    fun `remove takes one bookmark away, and its folder can be added again`() =
        runBlocking {
            repo.add(music, "Music")
            repo.add(card.child("ROMs"), "ROMs")

            repo.remove(
                repo
                    .observe()
                    .first()
                    .first { it.name == "Music" }
                    .id,
            )

            assertEquals(listOf("ROMs"), names())
            assertTrue(repo.add(music, "Music"))
            assertEquals(listOf("ROMs", "Music"), names())
        }
}
