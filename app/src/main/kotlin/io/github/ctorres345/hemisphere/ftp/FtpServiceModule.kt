package io.github.ctorres345.hemisphere.ftp

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
internal interface FtpServiceModule {
    @Binds
    fun starter(starter: ForegroundFtpServiceStarter): FtpServiceStarter
}
