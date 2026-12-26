package io.github.ctorres345.hemisphere.feature.browser.receive

import android.database.SQLException
import io.github.ctorres345.hemisphere.core.domain.files.DescribeReceivedFilesUseCase
import io.github.ctorres345.hemisphere.core.domain.files.GetFolderLockUseCase
import io.github.ctorres345.hemisphere.core.domain.files.SaveReceivedFilesResult
import io.github.ctorres345.hemisphere.core.domain.files.SaveReceivedFilesUseCase
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import io.github.ctorres345.hemisphere.core.model.archive
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The part of `BrowserViewModel` that takes files from another app and saves them in the folder the user picks. */
internal class ReceiveActions(
    private val scope: CoroutineScope,
    private val describe: DescribeReceivedFilesUseCase,
    private val save: SaveReceivedFilesUseCase,
    private val getFolderLock: GetFolderLockUseCase,
    private val state: () -> BrowserUiState,
    private val emit: (ReceiveResult) -> Unit,
) {
    private var reading: Deferred<List<ReceivedFile>>? = null
    private var saving: Job? = null

    /** Whether the job is being queued, which nothing takes back. */
    private var isQueueing = false

    fun onIntent(intent: ReceiveIntent) {
        when (intent) {
            is ReceiveIntent.Arrived -> {
                onArrived(intent.uris)
            }

            is ReceiveIntent.Save -> {
                onSave(intent.into)
            }

            ReceiveIntent.Cancel -> {
                onCancel()
            }

            ReceiveIntent.EndHandled -> {
                emit(ReceiveResult.EndHandled)
            }
        }
    }

    /** A recreated screen says again what it was sent. */
    private fun onArrived(uris: List<String>) {
        if (state().received?.uris == uris) return
        stop()
        emit(ReceiveResult.Arrived(uris))
        reading =
            scope.async {
                describe(uris).also { emit(ReceiveResult.Described(uris, it)) }
            }
    }

    /** Another app may take long to name its files, so a save asked for meanwhile waits for that. */
    private fun onSave(into: FsPath) {
        val uris = state().waitingFiles?.uris
        val files = reading
        if (uris == null || files == null) return
        if (saving?.isActive == true || state().activePane?.tab?.folder != into || into.archive != null) return
        saving =
            scope.launch {
                val named = files.await()
                if (named.isNotEmpty()) emit(queue(uris, named, into))
            }
    }

    /** Too late once the job is being queued: the tray then goes because the files are saved. */
    private fun onCancel() {
        if (isQueueing) return
        stop()
        emit(ReceiveResult.Cancelled)
    }

    private suspend fun queue(
        uris: List<String>,
        files: List<ReceivedFile>,
        into: FsPath,
    ): ReceiveResult =
        if (getFolderLock(into).locked) {
            ReceiveResult.Refused(ReceiveRefusal.Private)
        } else {
            // A job half queued must not be lost as the screen goes.
            withContext(NonCancellable) {
                isQueueing = true
                try {
                    when (val saved = save(files, into)) {
                        SaveReceivedFilesResult.Queued -> {
                            ReceiveResult.Queued(uris, files.size, into)
                        }

                        SaveReceivedFilesResult.TooMany -> {
                            ReceiveResult.Refused(ReceiveRefusal.TooMany)
                        }

                        SaveReceivedFilesResult.InUse -> {
                            ReceiveResult.Refused(ReceiveRefusal.InUse)
                        }

                        is SaveReceivedFilesResult.Failed -> {
                            ReceiveResult.Refused(
                                ReceiveRefusal.Unreadable(saved.error),
                            )
                        }
                    }
                } catch (ignored: SQLException) {
                    ReceiveResult.Refused(ReceiveRefusal.NotSaved)
                } finally {
                    isQueueing = false
                }
            }
        }

    private fun stop() {
        reading?.cancel()
        saving?.cancel()
    }
}
