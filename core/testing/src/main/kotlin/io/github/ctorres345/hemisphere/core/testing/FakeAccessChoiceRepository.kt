package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.data.access.AccessChoiceRepository
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException

/** The access choice held in memory. While [failWrites] is true saving it fails, as on a full disk. */
class FakeAccessChoiceRepository : AccessChoiceRepository {
    override val browsesWithoutAccess = MutableStateFlow(false)

    var failWrites = false

    override suspend fun saveBrowsesWithoutAccess() {
        if (failWrites) throw IOException("No space left on device")
        browsesWithoutAccess.value = true
    }
}
