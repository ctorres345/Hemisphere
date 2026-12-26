package io.github.ctorres345.hemisphere

import android.app.Application
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import io.github.ctorres345.hemisphere.core.data.crash.CrashReportRepository
import io.github.ctorres345.hemisphere.core.jobs.MountScan
import io.github.ctorres345.hemisphere.ftp.FtpServiceHost
import io.github.ctorres345.hemisphere.jobs.JobServiceHost
import javax.inject.Inject

/**
 * The Hilt root (architecture §9): the only `@HiltAndroidApp`. It installs the [CrashHandler], then starts the
 * mount scan and the watches that run the job service and, once the user starts the FTP server, its service.
 */
@HiltAndroidApp
open class HemisphereApplication : Application() {
    @Inject lateinit var crashReports: CrashReportRepository

    @Inject lateinit var mountScan: Lazy<MountScan>

    @Inject lateinit var jobServiceHost: Lazy<JobServiceHost>

    @Inject lateinit var ftpServiceHost: Lazy<FtpServiceHost>

    override fun onCreate() {
        super.onCreate()
        Thread.setDefaultUncaughtExceptionHandler(
            CrashHandler(crashReports, next = Thread.getDefaultUncaughtExceptionHandler()),
        )
        startWatches()
    }

    /** Open for tests, which have no shared storage for the real queue. */
    protected open fun startWatches() {
        mountScan.get().start()
        jobServiceHost.get().start()
        ftpServiceHost.get().start()
    }
}
