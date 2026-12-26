package io.github.ctorres345.hemisphere.core.ftp

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.ctorres345.hemisphere.core.ftp.files.Uploads
import io.github.ctorres345.hemisphere.core.jobs.MountTask

@Module
@InstallIn(SingletonComponent::class)
internal interface FtpModule {
    @Binds
    fun ftpServer(server: DeviceFtpServer): FtpServer

    @Binds
    fun localNetwork(network: AndroidLocalNetwork): LocalNetwork

    @Binds
    @IntoSet
    fun leftoverUploads(uploads: Uploads): MountTask
}
