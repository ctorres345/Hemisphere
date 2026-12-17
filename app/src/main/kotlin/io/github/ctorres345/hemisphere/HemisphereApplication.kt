package io.github.ctorres345.hemisphere

import android.app.Application
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import io.github.ctorres345.hemisphere.core.jobs.rename.MountScan
import javax.inject.Inject

/** The Hilt root (architecture §9): the only `@HiltAndroidApp`. It starts the mount scan. */
@HiltAndroidApp
class HemisphereApplication : Application() {
    @Inject lateinit var mountScan: Lazy<MountScan>

    override fun onCreate() {
        super.onCreate()
        mountScan.get().start()
    }
}
