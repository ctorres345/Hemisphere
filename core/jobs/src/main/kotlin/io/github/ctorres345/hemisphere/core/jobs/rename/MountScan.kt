package io.github.ctorres345.hemisphere.core.jobs.rename

import dagger.Lazy
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Runs the mount scan for each volume when it appears: the ones mounted at start, then each card
 * or drive that is added (and added again after removal). Today the scan is [RenameRecovery];
 * HEM-50 adds its temp-file sweep here. The app calls [start] once, from `Application.onCreate`;
 * the volumes and `state.db` are opened on the IO dispatcher, never on the main thread.
 */
@Singleton
class MountScan
    @Inject
    constructor(
        private val volumes: Lazy<VolumeRepository>,
        private val renames: Lazy<RenameRecovery>,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

        fun start() {
            scope.launch { guarded { watch() } }
        }

        private suspend fun watch() {
            var mounted = emptySet<VolumeId>()
            volumes.get().observeVolumes().collect { list ->
                val now = list.mapTo(mutableSetOf()) { it.id }
                (now - mounted).forEach { volume -> guarded { renames.get().recover(volume) } }
                mounted = now
            }
        }

        /**
         * Never crashes the app: a scan that fails (a locked `state.db`, an I/O error) waits for its
         * volume's next mount, and a watch that cannot start waits for the next app start.
         */
        @Suppress("TooGenericExceptionCaught", "SwallowedException")
        private suspend fun guarded(block: suspend () -> Unit) {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {
            }
        }
    }
