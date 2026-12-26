package io.github.ctorres345.hemisphere.core.data.text

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import kotlinx.coroutines.CoroutineDispatcher
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object TextFileModule {
    @Provides
    @Singleton
    fun textFileRepository(
        @ApplicationContext context: Context,
        volumes: VolumeRepository,
        claims: FileClaims,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): TextFileRepository =
        ProviderTextFiles(volumes, claims, SaveJournal(PrivateFiles(context, "text-saves")), ioDispatcher)

    @Provides
    @Singleton
    fun textDraftRepository(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): TextDraftRepository = FileTextDrafts(PrivateFiles(context, "text-drafts"), ioDispatcher)
}
