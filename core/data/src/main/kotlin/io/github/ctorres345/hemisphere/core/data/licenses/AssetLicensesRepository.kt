package io.github.ctorres345.hemisphere.core.data.licenses

import android.content.res.AssetManager
import com.mikepenz.aboutlibraries.Libs
import io.github.ctorres345.hemisphere.core.model.License
import io.github.ctorres345.hemisphere.core.model.LicensedLibrary
import io.github.ctorres345.hemisphere.core.model.Licenses
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Reads the files the build puts in the APK (`LicensesConvention.kt` in build-logic). */
internal class AssetLicensesRepository(
    private val assets: AssetManager,
    private val ioDispatcher: CoroutineDispatcher,
) : LicensesRepository {
    override suspend fun licenses(): Licenses =
        withContext(ioDispatcher) {
            Licenses(appLicense = read("licenses/app.txt"), libraries = parseLibraries(read("licenses/libraries.json")))
        }

    private fun read(asset: String): String = assets.open(asset).bufferedReader().use { it.readText() }
}

internal fun parseLibraries(json: String): List<LicensedLibrary> =
    Libs
        .Builder()
        .withJson(json)
        .build()
        .libraries
        .map { library ->
            LicensedLibrary(
                id = library.uniqueId,
                name = library.name.ifBlank { library.uniqueId },
                version = library.artifactVersion.orEmpty(),
                licenses =
                    library.licenses
                        .map { License(it.name, it.licenseContent.orEmpty()) }
                        .sortedBy { it.name },
            )
        }
