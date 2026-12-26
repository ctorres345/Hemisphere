package io.github.ctorres345.hemisphere

import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ctorres345.hemisphere.feature.browser.receive.ReceivedEnd
import io.github.ctorres345.hemisphere.feature.browser.receive.SentFiles

/** What another app sent to this Activity, until it is saved or dropped. [close] goes back to that app. */
internal class Inbox(
    private val close: () -> Unit,
) {
    var sent by mutableStateOf<SentFiles?>(null)
        private set

    /** Takes the files that [intent] sends, and says whether it is such an intent. */
    fun take(intent: Intent): Boolean {
        val uris = SendRequest.urisOf(intent) ?: return false
        sent =
            SentFiles(uris) { end ->
                sent = null
                if (end == ReceivedEnd.Cancelled) close()
            }
        return true
    }
}
