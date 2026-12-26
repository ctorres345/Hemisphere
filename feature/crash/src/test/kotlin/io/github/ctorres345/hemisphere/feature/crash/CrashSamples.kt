package io.github.ctorres345.hemisphere.feature.crash

internal object CrashSamples {
    val report =
        """
        Hemisphere crash report
        Report it at: https://github.com/ctorres345/Hemisphere/issues

        App: 1.0.0
        Android: 13 (API 33)
        Device: Retroid Pocket Classic

        java.lang.IllegalStateException (message left out)
        """.trimIndent() +
            (1..40).joinToString("") { "\n  at $PACKAGE.feature.browser.PaneListing.show(PaneListing.kt:$it)" }

    private const val PACKAGE = "io.github.ctorres345.hemisphere"
}
