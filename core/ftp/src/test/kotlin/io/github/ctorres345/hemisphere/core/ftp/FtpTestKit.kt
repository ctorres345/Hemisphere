package io.github.ctorres345.hemisphere.core.ftp

import io.github.ctorres345.hemisphere.core.data.ftp.FtpSettingsRepository
import io.github.ctorres345.hemisphere.core.data.ftp.PendingUpload
import io.github.ctorres345.hemisphere.core.data.ftp.UploadJournal
import io.github.ctorres345.hemisphere.core.fs.FileSystemProvider
import io.github.ctorres345.hemisphere.core.fs.testing.FakeVolumeRepository
import io.github.ctorres345.hemisphere.core.fs.testing.InMemoryProvider
import io.github.ctorres345.hemisphere.core.ftp.engine.FtpEngine
import io.github.ctorres345.hemisphere.core.ftp.files.Uploads
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.jobs.PathClaims
import io.github.ctorres345.hemisphere.core.model.FTP_USER_NAME
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.FsResult
import io.github.ctorres345.hemisphere.core.model.FtpServerState
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.junit.Assert.assertTrue
import org.junit.rules.ExternalResource
import java.lang.reflect.Proxy
import java.net.InetAddress

internal const val PASSWORD = "k7m2pq9x"

internal val loopback: InetAddress = InetAddress.getByName("127.0.0.1")

/**
 * [InMemoryProvider] with symbolic links: each path in [links] is one, whatever is behind it. And as on a card, a name
 * in [aliases] opens the entry with the name it stands for, wherever it is in a path.
 */
internal class LinkedProvider(
    val memory: InMemoryProvider = InMemoryProvider(),
) : FileSystemProvider by memory {
    val links = mutableSetOf<FsPath>()
    val aliases = mutableMapOf<String, String>()

    /** Set it to have renaming to a name it holds for fail. */
    var refusesName: (String) -> Boolean = { false }

    override suspend fun rename(
        path: FsPath,
        newName: String,
    ) = if (refusesName(newName)) FsResult.Err(FsError.AccessDenied) else memory.rename(path, newName)

    private fun FsPath.real(): FsPath =
        segments.fold(FsPath.root(volume, caseInsensitive)) { path, name -> path.child(aliases[name] ?: name) }

    override suspend fun stat(path: FsPath) = memory.stat(path.real())

    override suspend fun openRead(
        path: FsPath,
        offset: Long,
    ) = memory.openRead(path.real(), offset)

    override suspend fun delete(path: FsPath) = memory.delete(path.real())

    override suspend fun isLink(path: FsPath): Boolean = path in links
}

internal class FakeFtpSettings : FtpSettingsRepository {
    override val settings = MutableStateFlow(FtpSettings(port = 0))
    var password = PASSWORD

    override suspend fun setFolder(folder: FsPath) = settings.update { it.copy(folder = folder) }

    override suspend fun setAllowsChanges(allows: Boolean) = settings.update { it.copy(allowsChanges = allows) }

    override suspend fun setPort(port: Int) = settings.update { it.copy(port = port) }

    override suspend fun password(): String = password

    override suspend fun newPassword(): String = "new".also { password = it }
}

internal class FakeUploadJournal : UploadJournal {
    val uploads = MutableStateFlow<Set<PendingUpload>>(emptySet())

    override suspend fun pending(): Set<PendingUpload> = uploads.value

    override suspend fun add(upload: PendingUpload) = uploads.update { it + upload }

    override suspend fun remove(upload: PendingUpload) = uploads.update { it - upload }
}

internal class FakeLocalNetwork : LocalNetwork {
    override val address = MutableStateFlow<InetAddress?>(loopback)
    var allowed = true

    override fun isAllowed(): Boolean = allowed
}

/** Only the claims of a queue: the server uses nothing else of it. */
internal class ClaimsOnly : JobQueue by unused() {
    private val claims = PathClaims()

    /** Claims [path], as a job that works on it does, until the test ends. */
    fun use(path: FsPath) = assertTrue(claims.take(listOf(path)))

    override suspend fun <T : Any> withClaim(
        paths: List<FsPath>,
        block: suspend () -> T,
    ): T? = claims.hold(paths, block = block)

    private companion object {
        fun unused(): JobQueue =
            Proxy.newProxyInstance(JobQueue::class.java.classLoader, arrayOf(JobQueue::class.java)) { _, method, _ ->
                error("unused: ${method.name}")
            } as JobQueue
    }
}

/** The real server on this computer's own address, over files in memory. `/share` is the shared folder. */
internal class RunningFtp : ExternalResource() {
    val files = LinkedProvider()
    val root: FsPath = FsPath.root(FakeVolumeRepository.TEST_VOLUME)
    val folder: FsPath = root.child("share")
    val volumes = FakeVolumeRepository(files, root)
    val settings = FakeFtpSettings()
    val network = FakeLocalNetwork()
    val queue = ClaimsOnly()
    val journal = FakeUploadJournal()
    val uploads = Uploads(volumes, queue, journal)
    val server =
        DeviceFtpServer(settings, network, FtpFiles(volumes, queue, uploads), Dispatchers.IO).apply {
            limits = FtpEngine.Limits(loginDelayMs = 0)
        }
    private val opened = mutableListOf<FTPClient>()

    override fun before() {
        files.memory.addFolder(folder)
        runBlocking { settings.setFolder(folder) }
    }

    override fun after() {
        opened.forEach { if (it.isConnected) it.disconnect() }
        stop()
    }

    /** Starts it and waits for its answer. */
    fun start(): FtpServerState {
        server.start()
        return state { it !is FtpServerState.Starting }
    }

    fun stop(): FtpServerState {
        server.stop()
        return state { it is FtpServerState.Off }
    }

    /** The first state that [matches]. */
    fun state(matches: (FtpServerState) -> Boolean): FtpServerState =
        runBlocking { withTimeout(WAIT_MS) { server.state.first(matches) } }

    /** A client that is connected, not logged in. */
    fun connect(): FTPClient {
        val on = state { it is FtpServerState.On } as FtpServerState.On
        return FTPClient().also {
            opened += it
            it.defaultTimeout = WAIT_MS.toInt()
            it.controlEncoding = "UTF-8"
            it.connect(on.address, on.port)
        }
    }

    /** A client that is logged in, as one on a computer is: passive, with binary files. */
    fun login(): FTPClient =
        connect().also {
            assertTrue(it.login(FTP_USER_NAME, PASSWORD))
            it.enterLocalPassiveMode()
            it.setFileType(FTP.BINARY_FILE_TYPE)
        }

    fun allowChanges() = runBlocking { settings.setAllowsChanges(true) }

    fun put(
        name: String,
        text: String,
    ) = files.memory.putFile(name.split('/').fold(folder, FsPath::child), text.toByteArray())

    fun textOf(name: String): String? =
        files.memory
            .bytesOf(name.split('/').fold(folder, FsPath::child))
            ?.decodeToString()

    /** Every name in the shared folder, also the hidden ones. */
    fun names(): Set<String> =
        runBlocking { files.childNames(folder) }.let {
            (it as FsResult.Ok).value.toSet()
        }

    /** Waits until [condition] holds, for what the server does after its reply. */
    fun eventually(condition: () -> Boolean) {
        val end = System.nanoTime() + WAIT_MS * 1_000_000
        while (!condition()) {
            assertTrue("it never happened", System.nanoTime() < end)
            Thread.sleep(10)
        }
    }

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
