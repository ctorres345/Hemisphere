package io.github.ctorres345.hemisphere.core.data.ftp

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FtpRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** Reads only what it wrote itself, as a Keystore key that can be lost. */
    private class FakeCipher : PasswordCipher {
        var key = 1

        override fun encrypt(password: String) = "$key:${password.reversed()}"

        override fun decrypt(saved: String) =
            saved.substringAfter(':').reversed().takeIf { saved.substringBefore(':') == "$key" }
    }

    private val cipher = FakeCipher()
    private val file by lazy { folder.root.resolve("ftp.preferences_pb") }
    private val roms = FsPath.root(VolumeId("sd"), caseInsensitive = true).child("RO|Ms")

    private fun TestScope.repository() =
        DataStoreFtpRepository(PreferenceDataStoreFactory.create(scope = backgroundScope) { file }, cipher)

    @Test
    fun `it shares nothing and is read only until the user says otherwise`() =
        runTest {
            val repository = repository()
            assertEquals(FtpSettings(folder = null, allowsChanges = false, port = 2121), repository.settings.first())

            repository.setFolder(roms)
            repository.setAllowsChanges(true)
            repository.setPort(3000)

            assertEquals(FtpSettings(roms, true, 3000), repository.settings.first())
        }

    @Test
    fun `a port an app cannot open is refused`() =
        runTest {
            val repository = repository()
            listOf(0, 21, 1023, 65_536).forEach { port ->
                assertTrue(runCatching { repository.setPort(port) }.isFailure)
            }
            assertEquals(2121, repository.settings.first().port)
        }

    @Test
    fun `the password is random, stays the same, and is not in the file as it is`() =
        runTest {
            val repository = repository()
            val password = repository.password()
            assertTrue(password, password.matches(Regex("[2-9a-hjkmnp-z]{12}")))
            assertEquals(password, repository.password())
            assertFalse(password in file.readBytes().decodeToString())

            val next = repository.newPassword()
            assertNotEquals(password, next)
            assertEquals(next, repository.password())
        }

    @Test
    fun `a password that cannot be read any more is replaced`() =
        runTest {
            val repository = repository()
            val password = repository.password()
            cipher.key = 2
            val next = repository.password()
            assertNotEquals(password, next)
            assertEquals(next, repository.password())
        }

    @Test
    fun `uploads are kept until they are removed`() =
        runTest {
            val repository = repository()
            val uploads = listOf("a", "b\n|").map { PendingUpload(roms.child(".temp-$it"), roms.child(it)) }
            uploads.forEach { repository.add(it) }
            assertEquals(uploads.toSet(), repository.pending())
            assertEquals(roms.child(".temp-a-old"), uploads.first().replaced)
            repository.remove(uploads.first())
            assertEquals(setOf(uploads.last()), repository.pending())
        }
}
