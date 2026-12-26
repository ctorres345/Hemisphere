package io.github.ctorres345.hemisphere.jobs

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.ctorres345.hemisphere.core.domain.files.ReceivedAccess

@Module
@InstallIn(SingletonComponent::class)
internal interface JobServiceModule {
    @Binds
    fun starter(starter: ForegroundJobServiceStarter): JobServiceStarter

    @Binds
    fun receivedAccess(access: JobServiceReceivedAccess): ReceivedAccess
}
