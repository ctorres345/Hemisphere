package io.github.ctorres345.hemisphere.core.data.access

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class AccessChoiceRepositoryTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun `the choice is unmade at first, then kept`() =
        runTest {
            val store =
                PreferenceDataStoreFactory.create(scope = backgroundScope) {
                    folder.root.resolve("access.preferences_pb")
                }
            val repository = DataStoreAccessChoiceRepository(store)
            assertFalse(repository.browsesWithoutAccess.first())

            repository.saveBrowsesWithoutAccess()

            assertTrue(repository.browsesWithoutAccess.first())
        }

    @Test
    fun `a read error counts as no choice, and is tried again`() =
        runTest {
            var reads = 0
            val saved = preferencesOf(booleanPreferencesKey("browses_without_access") to true)
            val failing =
                object : DataStore<Preferences> {
                    override val data: Flow<Preferences> =
                        flow {
                            if (reads++ ==
                                0
                            ) {
                                throw IOException("disk")
                            } else {
                                emit(saved)
                            }
                        }

                    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences) =
                        error("unused")
                }

            assertEquals(
                listOf(false, true),
                DataStoreAccessChoiceRepository(failing).browsesWithoutAccess.toList(),
            )
        }
}
