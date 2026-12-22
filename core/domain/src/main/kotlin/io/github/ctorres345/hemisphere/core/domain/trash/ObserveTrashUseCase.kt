package io.github.ctorres345.hemisphere.core.domain.trash

import io.github.ctorres345.hemisphere.core.jobs.trash.TrashRepository
import io.github.ctorres345.hemisphere.core.model.TrashItem
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

/**
 * Streams what is in Trash on the mounted volumes, last deleted first. An item without an
 * [origin][TrashItem.origin] can only be deleted for good.
 */
class ObserveTrashUseCase
    @Inject
    constructor(
        private val trash: TrashRepository,
    ) {
        operator fun invoke(): Flow<List<TrashItem>> = trash.observe()
    }
