package io.github.ctorres345.hemisphere.core.domain.bookmarks

import io.github.ctorres345.hemisphere.core.data.user.BookmarkRepository
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.fs.locate
import io.github.ctorres345.hemisphere.core.model.Bookmark
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import javax.inject.Inject

/**
 * Streams the bookmarks, oldest first, those on a card that is out too, each with its folder where the volumes have it
 * now. None when they cannot be read.
 */
class ObserveBookmarksUseCase
    @Inject
    constructor(
        private val bookmarks: BookmarkRepository,
        private val volumes: VolumeRepository,
    ) {
        operator fun invoke(): Flow<List<Bookmark>> =
            combine(bookmarks.observe().catch { emit(emptyList()) }, volumes.observeVolumes()) { saved, mounted ->
                saved.map { it.copy(folder = mounted.locate(it.folder)) }
            }.distinctUntilChanged()
    }
