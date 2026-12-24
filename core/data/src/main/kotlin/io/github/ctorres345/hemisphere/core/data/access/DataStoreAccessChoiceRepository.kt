package io.github.ctorres345.hemisphere.core.data.access

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import java.io.IOException

internal class DataStoreAccessChoiceRepository(
    private val store: DataStore<Preferences>,
) : AccessChoiceRepository {
    override val browsesWithoutAccess: Flow<Boolean> =
        store.data
            .retryWhen { cause, _ ->
                if (cause !is IOException) return@retryWhen false
                emit(emptyPreferences())
                delay(RETRY_MS) // read again, so a choice saved after the error is seen
                true
            }.map { it[CHOSEN] ?: false }

    override suspend fun saveBrowsesWithoutAccess() {
        store.edit { it[CHOSEN] = true }
    }

    private companion object {
        val CHOSEN = booleanPreferencesKey("browses_without_access")
        const val RETRY_MS = 1_000L
    }
}
