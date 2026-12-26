package io.github.ctorres345.hemisphere.core.fs.preview

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.ctorres345.hemisphere.core.fs.FileFactsReader
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.platform.FilePreviews
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object PreviewModule {
    /** In the cache folder: Android empties it when it needs the space, and never backs it up. */
    @Provides
    @Singleton
    fun filePreviews(
        @ApplicationContext context: Context,
        volumes: VolumeRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): FilePreviews =
        CachedFilePreviews(
            volumes = volumes,
            maker = AndroidPreviewMaker(context),
            disk = PreviewDiskCache(context.cacheDir.resolve("previews")),
            ioDispatcher = ioDispatcher,
        )

    @Provides
    fun fileFacts(
        @ApplicationContext context: Context,
        volumes: VolumeRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): FileFactsReader = AndroidFileFactsReader(context, volumes, ioDispatcher)
}
