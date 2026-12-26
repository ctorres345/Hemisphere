package io.github.ctorres345.hemisphere

import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.content.IntentCompat

/** The intent with which another app sends files through the share sheet. */
internal object SendRequest {
    private const val TAG = "HemisphereReceive"

    /**
     * The URIs of the files that [intent] sends, none when it sends text or nothing. Null for any other intent, and
     * when Recents only repeats an old one: its files may no longer be read then.
     */
    fun urisOf(intent: Intent): List<String>? {
        val repeated = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val sends = intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE
        if (repeated || !sends) return null
        val streams = extras(intent)
        // The clip data of a text can hold a picture that only shows what the text is about.
        val isText = streams?.isEmpty() == true && intent.hasExtra(Intent.EXTRA_TEXT)
        return if (isText) emptyList() else streams.orEmpty().ifEmpty { clip(intent) }
    }

    /** `null` when the extras cannot be read: another app may put anything there, such as a class of its own. */
    private fun extras(intent: Intent): List<String>? =
        @Suppress("TooGenericExceptionCaught") // Android throws a plain RuntimeException for some broken extras.
        try {
            streams(intent).map { it.toString() }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Another app sent something that cannot be read", e)
            null
        }

    private fun streams(intent: Intent): List<Uri> =
        if (intent.action == Intent.ACTION_SEND) {
            listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
        } else {
            // The list can hold anything another app put there, whatever its type says.
            IntentCompat
                .getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                .orEmpty()
                .filterIsInstance<Uri>()
        }

    /** Some apps only fill the clip data. */
    private fun clip(intent: Intent): List<String> {
        val clip = intent.clipData ?: return emptyList()
        return (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri?.toString() }
    }
}
