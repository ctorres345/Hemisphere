package io.github.ctorres345.hemisphere.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.retryWhen
import java.io.IOException

private const val RETRY_MS = 1_000L

/** What is saved, or nothing while the file cannot be read. It is read again, so a choice saved after that is seen. */
internal fun DataStore<Preferences>.dataOrDefaults(): Flow<Preferences> =
    data.retryWhen { cause, _ ->
        if (cause !is IOException) return@retryWhen false
        emit(emptyPreferences())
        delay(RETRY_MS)
        true
    }
