package io.github.ctorres345.hemisphere.core.data.access

import kotlinx.coroutines.flow.Flow

/**
 * Whether the user chose to go on without storage access. It belongs to one install, like the access itself, so
 * it is no setting and is never backed up: a reinstall asks again (architecture §8).
 */
interface AccessChoiceRepository {
    /** False until the user chooses. A read error counts as no choice. */
    val browsesWithoutAccess: Flow<Boolean>

    /** Throws [java.io.IOException] when it cannot be saved. */
    suspend fun saveBrowsesWithoutAccess()
}
