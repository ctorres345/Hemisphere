package io.github.ctorres345.hemisphere.feature.browser.receive

import androidx.compose.runtime.Immutable
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.ReceivedFile
import io.github.ctorres345.hemisphere.feature.browser.BrowserMessage
import io.github.ctorres345.hemisphere.feature.browser.BrowserUiState
import io.github.ctorres345.hemisphere.feature.browser.withMessage

/** What another app sent: the [uris] of its files, none when it sent something else. [onEnd] is called once. */
@Immutable
data class SentFiles(
    val uris: List<String>,
    val onEnd: (ReceivedEnd) -> Unit,
)

/** How the wait for a folder ended. */
enum class ReceivedEnd {
    /** The files are being saved, or none of them can be. */
    Done,

    /** The user saves nothing and goes back to the other app. */
    Cancelled,
}

/**
 * Files from another app that wait on the tray until the user has picked a folder. [files] is null while their names
 * are being read. With an [end] the tray is gone, and the screen still has to say so to the app.
 */
data class Received(
    val uris: List<String>,
    val files: List<ReceivedFile>? = null,
    val end: ReceivedEnd? = null,
) {
    val waits: Boolean get() = end == null
}

/** What the user, or the screen, did with received files. Wrapped in `BrowserIntent.Receive`. */
sealed interface ReceiveIntent {
    data class Arrived(
        val uris: List<String>,
    ) : ReceiveIntent

    /** Save into [into], the folder shown. Dropped unless it is still the open folder. */
    data class Save(
        val into: FsPath,
    ) : ReceiveIntent

    data object Cancel : ReceiveIntent

    /** The screen told the app about [Received.end]. */
    data object EndHandled : ReceiveIntent
}

/** What can change [Received]. Wrapped in `BrowserResult.Receive`. */
sealed interface ReceiveResult {
    data class Arrived(
        val uris: List<String>,
    ) : ReceiveResult

    /** The names of the files at [uris] are known. None is left when no one of them can be read. */
    data class Described(
        val uris: List<String>,
        val files: List<ReceivedFile>,
    ) : ReceiveResult

    /** A job saves [count] files in [into], those that came with [uris]. */
    data class Queued(
        val uris: List<String>,
        val count: Int,
        val into: FsPath,
    ) : ReceiveResult

    /** Nothing was queued, and the files still wait. */
    data class Refused(
        val reason: ReceiveRefusal,
    ) : ReceiveResult

    data object Cancelled : ReceiveResult

    data object EndHandled : ReceiveResult
}

/** Why nothing was saved. */
sealed interface ReceiveRefusal {
    /** Android keeps the folder private. */
    data object Private : ReceiveRefusal

    /** A job that is not finished changes the folder. */
    data object InUse : ReceiveRefusal

    /** More files than one job can hold. */
    data object TooMany : ReceiveRefusal

    /** The queue could not save the job, as when the device's own storage is full. */
    data object NotSaved : ReceiveRefusal

    data class Unreadable(
        val error: FsError,
    ) : ReceiveRefusal
}

/** The files that still wait for a folder. */
internal val BrowserUiState.waitingFiles: Received? get() = received?.takeIf { it.waits }

/** What a message about received files says. */
sealed interface ReceiveNotice {
    /** [folder] is the folder's name, null when it is not known. */
    data class Saving(
        val count: Int,
        val folder: String?,
    ) : ReceiveNotice

    /** The other app sent no file, or only ones that are never read. */
    data object NothingToSave : ReceiveNotice

    data class Refused(
        val reason: ReceiveRefusal,
    ) : ReceiveNotice
}

/** Pure: no I/O, no coroutines, no clock. */
internal fun reduceReceive(
    state: BrowserUiState,
    result: ReceiveResult,
): BrowserUiState =
    when (result) {
        is ReceiveResult.Arrived -> {
            state.copy(received = Received(result.uris))
        }

        is ReceiveResult.Described -> {
            val waiting = state.waitingFiles?.takeIf { it.uris == result.uris }
            when {
                waiting == null -> state
                result.files.isEmpty() -> state.ended(ReceivedEnd.Done).withNotice(ReceiveNotice.NothingToSave)
                else -> state.copy(received = waiting.copy(files = result.files))
            }
        }

        is ReceiveResult.Queued -> {
            // Another app may have sent new files meanwhile, which still wait.
            (if (state.received?.uris == result.uris) state.ended(ReceivedEnd.Done) else state)
                .withNotice(ReceiveNotice.Saving(result.count, state.nameOf(result.into)))
        }

        is ReceiveResult.Refused -> {
            state.withNotice(ReceiveNotice.Refused(result.reason))
        }

        ReceiveResult.Cancelled -> {
            state.ended(ReceivedEnd.Cancelled)
        }

        ReceiveResult.EndHandled -> {
            if (state.received?.waits == false) state.copy(received = null) else state
        }
    }

private fun BrowserUiState.ended(end: ReceivedEnd): BrowserUiState = copy(received = received?.copy(end = end))

private fun BrowserUiState.withNotice(notice: ReceiveNotice): BrowserUiState =
    withMessage(BrowserMessage.Kind.Receive(notice))
