package io.github.ctorres345.hemisphere

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import io.github.ctorres345.hemisphere.core.fs.IoDispatcher
import io.github.ctorres345.hemisphere.core.fs.VolumeRepository
import io.github.ctorres345.hemisphere.core.jobs.JobQueue
import io.github.ctorres345.hemisphere.core.model.FsPath
import io.github.ctorres345.hemisphere.core.model.JobKind
import io.github.ctorres345.hemisphere.core.model.JobRequest
import io.github.ctorres345.hemisphere.core.model.root
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Queues a copy from adb, to check long jobs by hand before the app has a Copy button. Open the app
 * first: Android 12+ refuses the job service while the app is in the background.
 *
 * ```
 * adb shell am broadcast -a io.github.ctorres345.hemisphere.debug.COPY \
 *   -n io.github.ctorres345.hemisphere/.DebugJobReceiver \
 *   --es from /sdcard/Download/big.bin --es to /sdcard/Documents
 * ```
 */
@AndroidEntryPoint
class DebugJobReceiver : BroadcastReceiver() {
    @Inject lateinit var queue: JobQueue

    @Inject lateinit var volumes: VolumeRepository

    @Inject @IoDispatcher
    lateinit var dispatcher: CoroutineDispatcher

    override fun onReceive(
        context: Context,
        intent: Intent,
    ) {
        val from = intent.getStringExtra("from")
        val to = intent.getStringExtra("to")
        val pending = goAsync()
        CoroutineScope(dispatcher).launch {
            try {
                val source = from?.let { path(it) }
                val target = to?.let { path(it) }
                if (source == null || target == null) {
                    Log.w(TAG, "No such volume: from=$from to=$to")
                } else {
                    val result = queue.enqueue(JobRequest(JobKind.Copy, listOf(source), target))
                    Log.i(TAG, "Copy $from to $to: $result")
                }
            } finally {
                pending.finish()
            }
        }
    }

    /** `/sdcard/...`, `/storage/emulated/0/...` or `/storage/<volume id>/...`. */
    private suspend fun path(absolute: String): FsPath? {
        val home = INTERNAL.firstOrNull { absolute == it || absolute.startsWith("$it/") }
        val names = absolute.removePrefix(home ?: "/storage").split('/').filter { it.isNotEmpty() }
        if (home != null) return names.fold(volumes.homeFolder()) { folder, name -> folder.child(name) }
        val volume = volumes.observeSettledVolumes().first().firstOrNull { it.id.value == names.firstOrNull() }
        return volume?.let { names.drop(1).fold(it.root()) { folder, name -> folder.child(name) } }
    }

    private companion object {
        const val TAG = "HemisphereJobs"

        @SuppressLint("SdCardPath") // What people type in adb, not where the app looks.
        val INTERNAL = listOf("/sdcard", "/storage/emulated/0")
    }
}
