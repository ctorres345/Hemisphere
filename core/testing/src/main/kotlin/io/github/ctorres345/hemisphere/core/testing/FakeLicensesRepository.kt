package io.github.ctorres345.hemisphere.core.testing

import io.github.ctorres345.hemisphere.core.data.licenses.LicensesRepository
import io.github.ctorres345.hemisphere.core.model.License
import io.github.ctorres345.hemisphere.core.model.LicensedLibrary
import io.github.ctorres345.hemisphere.core.model.Licenses

/** Licenses held in memory. */
class FakeLicensesRepository(
    private val licenses: Licenses = SAMPLE,
) : LicensesRepository {
    override suspend fun licenses(): Licenses = licenses

    companion object {
        private val apache = License("Apache License 2.0", "Apache License\n\nVersion 2.0, January 2004")
        private val bsd = License("BSD 3-Clause License", "Copyright 2008 Google Inc.")

        private val gplStart =
            """
            |                    GNU GENERAL PUBLIC LICENSE
            |                       Version 3, 29 June 2007
            |
            |                            Preamble
            |
            |  The GNU General Public License is a free, copyleft license for
            |software and other kinds of works.
            |
            |  The licenses for most software and other practical works are designed
            |to take away your freedom to share and change the works.  By contrast,
            |the GNU General Public License is intended to guarantee your freedom to
            |share and change all versions of a program--to make sure it remains free
            |software for all its users.
            """.trimMargin()

        val SAMPLE =
            Licenses(
                appLicense = gplStart,
                libraries =
                    listOf(
                        LicensedLibrary("androidx.activity:activity", "Activity", "1.13.0", listOf(apache)),
                        LicensedLibrary("com.google.dagger:dagger", "Dagger", "2.60.1", listOf(apache)),
                        LicensedLibrary("g:protobuf", "Preferences External Protobuf", "1.1.7", listOf(bsd)),
                    ),
            )
    }
}
