package io.github.ctorres345.hemisphere.core.designsystem

/**
 * What a [PasswordDialog] shows: the name of the locked [archive], whether the last password [isChecking] still, and
 * what came of it: it [isWrong], or another [problem].
 */
data class PasswordQuestion(
    val archive: String,
    val isChecking: Boolean = false,
    val isWrong: Boolean = false,
    val problem: String? = null,
)
