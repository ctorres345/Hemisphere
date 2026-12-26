package io.github.ctorres345.hemisphere.core.jobs

import android.content.Context
import android.os.SystemClock
import androidx.room.Room
import dagger.Binds
import dagger.MapKey
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoMap
import dagger.multibindings.IntoSet
import dagger.multibindings.Multibinds
import io.github.ctorres345.hemisphere.core.archive.ArchiveOpener
import io.github.ctorres345.hemisphere.core.archive.ArchiveVolumes
import io.github.ctorres345.hemisphere.core.data.text.FileClaims
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.RealVolumes
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.compress.CompressJobRunner
import io.github.ctorres345.hemisphere.core.jobs.copy.CopyJobRunner
import io.github.ctorres345.hemisphere.core.jobs.db.StateDatabase
import io.github.ctorres345.hemisphere.core.jobs.extract.ExtractJobRunner
import io.github.ctorres345.hemisphere.core.jobs.move.MoveJobRunner
import io.github.ctorres345.hemisphere.core.jobs.receive.ReceiveJobRunner
import io.github.ctorres345.hemisphere.core.jobs.rename.CreateEntryJobRunner
import io.github.ctorres345.hemisphere.core.jobs.rename.RenameJobRunner
import io.github.ctorres345.hemisphere.core.jobs.rename.RenameRecovery
import io.github.ctorres345.hemisphere.core.jobs.trash.DeleteFromTrashJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.PermanentDeleteJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.RestoreJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.RoomTrashRepository
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashJobRunner
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashRepository
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashRetention
import io.github.ctorres345.hemisphere.core.jobs.trash.TrashScan
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoJobRunner
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoNewFileJobRunner
import io.github.ctorres345.hemisphere.core.jobs.undo.UndoNewFolderJobRunner
import io.github.ctorres345.hemisphere.core.model.JobKind
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import javax.inject.Singleton

/** The key of a [JobRunner] in the `Map<JobKind, JobRunner>` multibinding. */
@MapKey
annotation class JobKindKey(
    val value: JobKind,
)

/** Declares the runner map and the mount tasks, and binds one runner per kind as the tickets add them. */
@Module
@InstallIn(SingletonComponent::class)
abstract class JobRunnersModule {
    @Multibinds
    abstract fun runners(): Map<JobKind, JobRunner>

    @Multibinds
    abstract fun mountTasks(): Set<MountTask>

    @Binds
    @IntoSet
    internal abstract fun renameRecovery(task: RenameRecovery): MountTask

    @Binds
    @IntoSet
    internal abstract fun trashScan(task: TrashScan): MountTask

    @Binds
    @IntoSet
    internal abstract fun trashRetention(task: TrashRetention): MountTask

    @Binds
    internal abstract fun trashRepository(repository: RoomTrashRepository): TrashRepository

    @Binds
    @IntoSet
    internal abstract fun leftoverTemps(task: LeftoverTemps): MountTask

    @Binds
    @IntoSet
    internal abstract fun textSaveRecovery(task: TextSaveRecovery): MountTask

    @Binds
    @IntoMap
    @JobKindKey(JobKind.Trash)
    internal abstract fun trash(runner: TrashJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.Delete)
    internal abstract fun delete(runner: PermanentDeleteJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.Restore)
    internal abstract fun restore(runner: RestoreJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.DeleteFromTrash)
    internal abstract fun deleteFromTrash(runner: DeleteFromTrashJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.Copy)
    internal abstract fun copy(runner: CopyJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.Move)
    internal abstract fun move(runner: MoveJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.Extract)
    internal abstract fun extract(runner: ExtractJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.Compress)
    internal abstract fun compress(runner: CompressJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.Receive)
    internal abstract fun receive(runner: ReceiveJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.Rename)
    internal abstract fun rename(runner: RenameJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.CreateFolder)
    internal abstract fun createFolder(runner: CreateEntryJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.CreateFile)
    internal abstract fun createFile(runner: CreateEntryJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.Undo)
    internal abstract fun undo(runner: UndoJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.UndoNewFolder)
    internal abstract fun undoNewFolder(runner: UndoNewFolderJobRunner): JobRunner

    @Binds
    @IntoMap
    @JobKindKey(JobKind.UndoNewFile)
    internal abstract fun undoNewFile(runner: UndoNewFileJobRunner): JobRunner
}

/**
 * Binds `state.db` and [JobQueue]. Migrations are added to the builder with each schema version
 * and never fall back to destructive migration (architecture §8).
 */
@Module
@InstallIn(SingletonComponent::class)
object JobsModule {
    @Provides
    @Singleton
    internal fun provideStateDatabase(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): StateDatabase =
        Room
            .databaseBuilder(context, StateDatabase::class.java, StateDatabase.FILE_NAME)
            .setQueryCoroutineContext(ioDispatcher)
            .build()

    /** Here, as this module knows which names the app keeps for itself. */
    @Provides
    @Singleton
    internal fun volumeRepository(
        @RealVolumes real: VolumeRepository,
        opener: ArchiveOpener,
    ): VolumeRepository = ArchiveVolumes(real, opener, InternalEntries::isReserved)

    @Provides
    @Singleton
    internal fun roomJobQueue(
        database: StateDatabase,
        runners: Map<JobKind, @JvmSuppressWildcards JobRunner>,
        volumes: VolumeRepository,
        leftovers: LeftoverTemps,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ): RoomJobQueue =
        RoomJobQueue(
            database = database,
            runners = runners,
            cards = QueueCards(volumes, leftovers),
            scope = CoroutineScope(SupervisorJob() + ioDispatcher),
            clock = SystemClock::elapsedRealtime,
        )

    @Provides
    internal fun jobQueue(queue: RoomJobQueue): JobQueue = queue

    /** The queue knows which files its jobs use, so it also answers for the text editor. */
    @Provides
    internal fun fileClaims(queue: RoomJobQueue): FileClaims = queue
}
