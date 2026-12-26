package io.github.ctorres345.hemisphere.core.fs

import android.content.Context
import android.os.Build
import android.os.Environment
import android.util.Log
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import io.github.ctorres345.hemisphere.core.model.Volume
import io.github.ctorres345.hemisphere.core.platform.ShareUriProvider
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/**
 * Binds the file-system layer (architecture §9). One [VolumeRepository] for the whole process, so
 * there is one provider per volume and one seeding lock.
 */
@Module
@InstallIn(SingletonComponent::class)
object FsModule {
    @Provides
    @Singleton
    fun storageAccess(
        @ApplicationContext context: Context,
    ): StorageAccess = AndroidStorageAccess(context)

    /** Not in the cache folder, which Android may empty while a job runs. */
    @Provides
    @Singleton
    fun scratchSpace(
        @ApplicationContext context: Context,
    ): ScratchSpace = LocalScratchSpace(context.noBackupFilesDir.resolve("scratch"))

    @Provides
    @Singleton
    fun lockedFolders(): LockedFolders = LockedFolders(Build.VERSION.SDK_INT)

    @Provides
    @Singleton
    @RealVolumes
    fun volumeRepository(
        @ApplicationContext context: Context,
        storageAccess: StorageAccess,
        volumeStore: VolumeStore,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): VolumeRepository {
        val mediaScanner = AndroidMediaScanner(context)
        return DeviceVolumeRepository(
            base =
                appHomeVolumes(
                    appFilesDir = context.filesDir,
                    primaryRoot = Environment.getExternalStorageDirectory(),
                    storageAccess = storageAccess,
                    ioDispatcher = ioDispatcher,
                    mediaScanner = mediaScanner,
                ),
            device =
                DeviceStorage(
                    source = AndroidVolumeSource(context),
                    storageAccess = storageAccess,
                    probe = FileVolumeProbe,
                    sdkInt = Build.VERSION.SDK_INT,
                    mediaScanner = mediaScanner,
                    saf = AndroidSafVolumes(context.contentResolver, ioDispatcher),
                ),
            volumeStore = volumeStore,
            ioDispatcher = ioDispatcher,
            // Lives as long as the process, like the singleton it serves.
            scope = CoroutineScope(SupervisorJob() + ioDispatcher),
            onChange = ::logVolumes,
        )
    }

    @Provides
    @Singleton
    fun shareUriProvider(
        @ApplicationContext context: Context,
        volumeRepository: VolumeRepository,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): ShareUriProvider =
        AndroidShareUriProvider(
            context,
            volumeRepository,
            ioDispatcher,
            OpenedCopies(context.cacheDir.resolve("opened"), ioDispatcher, CoroutineScope(SupervisorJob())),
        )

    @Provides
    @Singleton
    fun receivedFiles(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): ReceivedFiles = ResolverReceivedFiles(context, ioDispatcher)

    @Provides
    @Singleton
    fun grantRequests(): GrantRequests = ChannelGrantRequests()

    @Provides
    @Singleton
    fun treeGrants(
        @ApplicationContext context: Context,
        volumeRepository: VolumeRepository,
        volumeStore: VolumeStore,
    ): TreeGrants = StoreTreeGrants(volumeRepository, volumeStore, AndroidUriPermissions(context.contentResolver))

    /**
     * One debug line each time the removable volumes change, for the manual SD card check. Ids and
     * states only, never paths (ADR 0008).
     */
    private fun logVolumes(volumes: List<Volume>) {
        if (BuildConfig.DEBUG) {
            // A folder granted by hand is identified by its tree URI, which holds a path: never log it.
            val ids = volumes.map { if (it.kind == Volume.Kind.GrantedFolder) "granted-folder" else it.id.value }
            Log.d("HemisphereVolumes", volumes.zip(ids).joinToString { (it, id) -> "$id:${it.kind}:${it.access}" })
        }
    }
}
