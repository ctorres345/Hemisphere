package io.github.ctorres345.hemisphere.core.data.access

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import io.github.ctorres345.hemisphere.core.data.dataOrDefaults
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal class DataStoreAccessChoiceRepository(
    private val store: DataStore<Preferences>,
) : AccessChoiceRepository {
    override val browsesWithoutAccess: Flow<Boolean> =
        store
            .dataOrDefaults()
            .map { it[CHOSEN] ?: false }

    override suspend fun saveBrowsesWithoutAccess() {
        store.edit { it[CHOSEN] = true }
    }

    private companion object {
        val CHOSEN = booleanPreferencesKey("browses_without_access")
    }
}
