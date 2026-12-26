package io.github.ctorres345.hemisphere.core.data.crash

import android.content.Context
import android.os.Build
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.IOException

internal class FileCrashReportRepository(
    private val context: Context,
    private val ioDispatcher: CoroutineDispatcher,
) : CrashReportRepository {
    override fun save(error: Throwable) {
        val report = crashReport(error, crashSource())
        context.openFileOutput(FILE_NAME, Context.MODE_PRIVATE).use { it.write(report.encodeToByteArray()) }
    }

    override suspend fun report(): String? =
        withContext(ioDispatcher) {
            try {
                context.openFileInput(FILE_NAME).use { it.readBytes().decodeToString() }.ifEmpty { null }
            } catch (
                @Suppress("SwallowedException") e: IOException, // no crash, or a report nobody can read
            ) {
                null
            }
        }

    override suspend fun delete() {
        withContext(ioDispatcher) { context.deleteFile(FILE_NAME) }
    }

    private fun crashSource() =
        CrashSource(
            appVersion =
                context.packageManager
                    .getPackageInfo(context.packageName, 0)
                    .versionName
                    .orEmpty(),
            android = "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            device = "${Build.MANUFACTURER} ${Build.MODEL}",
        )

    private companion object {
        const val FILE_NAME = "crash-report.txt"
    }
}
