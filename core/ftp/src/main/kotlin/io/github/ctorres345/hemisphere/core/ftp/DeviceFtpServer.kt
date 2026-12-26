package io.github.ctorres345.hemisphere.core.ftp

import io.github.ctorres345.hemisphere.core.data.ftp.FtpSettingsRepository
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.fs.locate
import io.github.ctorres345.hemisphere.core.ftp.engine.FtpEngine
import io.github.ctorres345.hemisphere.core.ftp.engine.Share
import io.github.ctorres345.hemisphere.core.ftp.files.FolderChanges
import io.github.ctorres345.hemisphere.core.ftp.files.SharedFolder
import io.github.ctorres345.hemisphere.core.ftp.files.Uploads
import io.github.ctorres345.hemisphere.core.ftp.files.orNull
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.Entry
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FtpOffReason
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.InetAddress
import javax.inject.Inject
import javax.inject.Singleton

/** What the shared folder is made of. */
internal class FtpFiles
    @Inject
    constructor(
        val volumes: VolumeRepository,
        val queue: JobQueue,
        val uploads: Uploads,
    )

/**
 * [FtpServer] on this device's Wi-Fi or Ethernet address. One coroutine is one run, from [start] to its end: every
 * socket and file it opened is closed before [state] says `Off`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
internal class DeviceFtpServer
    @Inject
    constructor(
        private val settings: FtpSettingsRepository,
        private val network: LocalNetwork,
        private val files: FtpFiles,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) : FtpServer {
        private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
        private val lock = Any()
        private val current = MutableStateFlow<FtpServerState>(FtpServerState.Off())

        /** The run that is on, and why it was asked to end. Both under [lock]. */
        private var run: Job? = null
        private var stoppedFor: FtpOffReason? = null

        /** It was started again while that run still closes its files and sockets. Under [lock]. */
        private var startsAgain = false

        /** How long it waits for a login before it stops. */
        internal var idleMs = IDLE_MS
        internal var limits = FtpEngine.Limits()

        override val state: StateFlow<FtpServerState> = current.asStateFlow()

        /** A no waits, as the address comes a moment after its flow starts, or while the Wi-Fi changes. */
        @OptIn(FlowPreview::class) // debounce
        override val hasNetwork: Flow<Boolean> =
            network.address
                .map { it != null }
                .debounce { if (it) 0L else NO_NETWORK_MS }
                .distinctUntilChanged()

        override fun start() {
            synchronized(lock) {
                if (run == null) {
                    begin()
                } else if (stoppedFor != null) {
                    startsAgain = true
                    current.value = FtpServerState.Starting
                }
            }
        }

        private fun begin() {
            current.value = FtpServerState.Starting
            stoppedFor = null
            startsAgain = false
            var ended = FtpOffReason.Failed
            val job = scope.launch { ended = share() }
            run = job
            // Also when it was stopped before it began.
            job.invokeOnCompletion { finish(ended) }
        }

        override fun stop(reason: FtpOffReason) {
            synchronized(lock) {
                val running = run ?: return
                if (stoppedFor == null) stoppedFor = reason
                startsAgain = false
                running.cancel()
            }
        }

        /** Not after it was asked to stop: a start may have come since, and that shows `Starting`. */
        private fun showClients(on: FtpServerState.On) {
            synchronized(lock) { if (stoppedFor == null) current.value = on }
        }

        private fun finish(ended: FtpOffReason) {
            synchronized(lock) {
                run = null
                if (startsAgain) begin() else current.value = FtpServerState.Off(stoppedFor ?: ended)
            }
        }

        /** Runs until something ends it, and returns what. A crash in it stops the server, not the app. */
        @Suppress("TooGenericExceptionCaught", "SwallowedException")
        private suspend fun share(): FtpOffReason =
            try {
                if (network.isAllowed()) shareOnNetwork() else FtpOffReason.NoLocalNetworkAccess
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                FtpOffReason.Failed
            }

        private suspend fun shareOnNetwork(): FtpOffReason =
            coroutineScope {
                val addresses = network.address.stateIn(this)
                // Android may not have told yet of the network the device is on.
                val address = withTimeoutOrNull(NETWORK_MS) { addresses.filterNotNull().first() }
                val chosen = settings.settings.stateIn(this)
                val saved = chosen.value.folder
                val folder = saved?.let { find(it) }
                val end =
                    when {
                        address == null -> FtpOffReason.NoNetwork
                        saved == null -> FtpOffReason.NoFolder
                        folder == null -> FtpOffReason.FolderUnavailable
                        else -> serve(address, addresses, SharedFolder(folder, files.volumes), chosen)
                    }
                coroutineContext.cancelChildren()
                end
            }

        /** The [saved] folder where its storage has it now; null when it is not there. */
        private suspend fun find(saved: FsPath): FsPath? {
            files.volumes.awaitVolume(saved.volume)
            val folder =
                files.volumes
                    .observeVolumes()
                    .first()
                    .locate(saved)
            val entry =
                files.volumes
                    .providerFor(folder.volume)
                    .orNull()
                    ?.stat(folder)
                    ?.orNull()
            return folder.takeIf { entry?.kind == Entry.Kind.Folder }
        }

        private suspend fun serve(
            address: InetAddress,
            addresses: Flow<InetAddress?>,
            folder: SharedFolder,
            chosen: StateFlow<FtpSettings>,
        ): FtpOffReason {
            val changes = FolderChanges(folder, files.queue) { chosen.value.allowsChanges }
            // A call that fails ends alone; the end of this run ends them all.
            val calls = SupervisorJob(currentCoroutineContext()[Job])
            val share = Share(folder, changes, files.uploads, calls + ioDispatcher)
            val engine = FtpEngine(address, settings.password(), share, limits)
            try {
                val on = FtpServerState.On(address.hostAddress.orEmpty(), engine.open(chosen.value.port))
                val clients = engine.clients.map { it.values.toList() }
                return merge(
                    addresses.transform { if (it != address) emit(FtpOffReason.NetworkGone) },
                    clients.transformLatest {
                        showClients(on.copy(clients = it))
                        if (it.isEmpty()) {
                            delay(idleMs)
                            emit(FtpOffReason.Idle)
                        }
                    },
                ).first()
            } finally {
                calls.cancel()
                withContext(NonCancellable) { engine.close() }
            }
        }

        private companion object {
            const val IDLE_MS = 15 * 60 * 1_000L
            const val NETWORK_MS = 2_000L
            const val NO_NETWORK_MS = 500L
        }
    }
