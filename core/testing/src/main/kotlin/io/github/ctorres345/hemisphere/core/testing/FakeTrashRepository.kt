package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.jobs.trash.TrashRepository
import io.github.ctorres345.hemisphere.core.model.TrashItem
import kotlinx.coroutines.flow.MutableStateFlow

/** Trash held in memory: a test sets [items]. */
class FakeTrashRepository(
    initial: List<TrashItem> = emptyList(),
) : TrashRepository {
    val items = MutableStateFlow(initial)

    override fun observe() = items
}
