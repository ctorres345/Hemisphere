package io.github.ctorres345.hemisphere.core.domain.files

import io.github.ctorres345.hemisphere.core.data.user.FolderViewRepository
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.ViewMode
import javax.inject.Inject

/** Saves whether one folder shows as a list or a grid; open listings of it say so at once. */
class SetFolderViewUseCase
    @Inject
    constructor(
        private val folderViews: FolderViewRepository,
    ) {
        suspend operator fun invoke(
            folder: FsPath,
            view: ViewMode,
        ) = folderViews.setView(folder, view)
    }
