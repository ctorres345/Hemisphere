package io.github.ctorres345.hemisphere.core.archive

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.ctorres345.hemisphere.core.model.ArchiveType

/** The format that reads archives of [type]: a new type does not compile until it has one here. */
private fun formatOf(type: ArchiveType): ArchiveFormat =
    when (type) {
        ArchiveType.Zip -> ZipFormat
    }

/** Archives of every [ArchiveType]. */
fun allArchives(): Archives = CheckedArchives(::formatOf)

/** Binds [Archives]. */
@Module
@InstallIn(SingletonComponent::class)
internal object ArchiveModule {
    @Provides
    fun archives(): Archives = allArchives()
}
