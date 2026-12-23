package io.github.ctorres345.hemisphere.core.jobs

import android.os.SystemClock
import dagger.Lazy
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.model.VolumeId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** One part of the mount scan: work a volume needs each time it appears. Bound into `Set<MountTask>`. */
fun interface MountTask {
    /** Whether it also runs once a day, for each mounted volume, while the app runs. */
    val isDaily: Boolean get() = false

    /** `true` once done; `false` (or an exception) has the scan try again while the volume stays. */
    suspend fun onMount(volume: VolumeId): Boolean
}

/**
 * Runs every [MountTask] for each volume when it appears: the ones mounted at start, then each
 * card or drive that is added (and added again after removal). A daily task runs again every day the app
 * stays alive, unless its last run is still being tried; nothing wakes the device for it. The app calls
 * [start] once, from `Application.onCreate`; the volumes and `state.db` are opened on the IO dispatcher,
 * never on the main thread.
 */
@Singleton
class MountScan
    @Inject
    constructor(
        private val volumes: Lazy<VolumeRepository>,
        private val tasks: Lazy<Set<@JvmSuppressWildcards MountTask>>,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)

        @Volatile private var mounted = emptySet<VolumeId>()

        private val latestRuns = ConcurrentHashMap<Pair<VolumeId, MountTask>, Job>()

        /** The first wait before a task is tried again; it doubles up to [MAX_RETRY_MS]. */
        @Volatile internal var retryMs = RETRY_MS

        /** Time since boot, so a changed clock moves no day. */
        @Volatile internal var clock: () -> Long = SystemClock::elapsedRealtime

        /** How often to look whether a day has passed: a wait stops while the device sleeps, [clock] does not. */
        @Volatile internal var dayCheckMs = DAY_CHECK_MS

        /** Watches the volumes until the process ends; a watch that fails starts again after [RETRY_MS]. */
        fun start() {
            scope.launch {
                while (isActive) {
                    guarded {
                        watch()
                        true
                    }
                    delay(RETRY_MS)
                }
            }
            // Read here, not in the coroutine: a late start of the coroutine would count the day from then.
            val started = clock()
            scope.launch { runDailyTasks(started) }
        }

        private suspend fun runDailyTasks(started: Long) {
            var last = started
            while (true) {
                delay(dayCheckMs)
                if (clock() - last >= DAY_MS) {
                    last = clock()
                    mounted.forEach { volume ->
                        launchTasks(volume) {
                            it.isDaily &&
                                latestRuns[volume to it]?.isActive != true
                        }
                    }
                }
            }
        }

        private suspend fun watch() {
            mounted = emptySet()
            volumes.get().observeVolumes().collect { list ->
                val now = list.filter { it.isReachable }.mapTo(mutableSetOf()) { it.id }
                val added = now - mounted
                mounted = now
                added.forEach { launchTasks(it) }
            }
        }

        /** Runs each task of one volume in its own coroutine, so a slow or retrying task never holds back another. */
        private fun launchTasks(
            volume: VolumeId,
            which: (MountTask) -> Boolean = { true },
        ) {
            scope.launch {
                tasks.get().filter(which).forEach { task ->
                    latestRuns[volume to task] = launch { untilDone(volume) { task.onMount(volume) } }
                }
            }
        }

        /** Tries [block] again, waiting longer each time, until it is done or [volume] goes away. */
        private suspend fun untilDone(
            volume: VolumeId,
            block: suspend () -> Boolean,
        ) {
            var wait = retryMs
            while (!guarded(block) && volume in mounted) {
                delay(wait)
                wait = (wait * 2).coerceAtMost(MAX_RETRY_MS)
            }
        }

        /** Never crashes the app: a task or watch that fails (a locked `state.db`, an I/O error) is tried again. */
        @Suppress("TooGenericExceptionCaught", "SwallowedException") // Best effort: the caller tries again.
        private suspend fun guarded(block: suspend () -> Boolean): Boolean =
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (ignored: Exception) {
                false
            }

        private companion object {
            const val RETRY_MS = 5_000L
            const val MAX_RETRY_MS = 300_000L
            const val DAY_MS = 86_400_000L
            const val DAY_CHECK_MS = 3_600_000L
        }
    }
