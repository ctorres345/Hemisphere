package io.github.ctorres345.hemisphere.feature.browser.rename

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.model.FsError
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.messageRes

/** The words for each problem (design-system §5: an icon and a text, never color alone). */
@Composable
internal fun NameProblem.text(): String =
    when (this) {
        is NameProblem.IllegalCharacter -> stringResource(R.string.name_error_character, character.toString())
        else -> stringResource(messageRes())
    }

@StringRes
internal fun NameProblem.messageRes(): Int =
    when (this) {
        NameProblem.Empty -> R.string.name_error_empty
        is NameProblem.IllegalCharacter -> R.string.name_error_character
        NameProblem.TooLong -> R.string.name_error_too_long
        NameProblem.BadEnding -> R.string.name_error_ending
        NameProblem.NotAllowed -> R.string.name_error_not_allowed
        NameProblem.Taken -> R.string.name_error_taken
        NameProblem.InUse -> R.string.name_error_in_use
        NameProblem.NotSaved -> R.string.name_error_generic
        is NameProblem.Failed -> error.writeMessageRes()
    }

@StringRes
internal fun FsError.writeMessageRes(): Int =
    when (this) {
        FsError.AccessDenied -> {
            R.string.name_error_access_denied
        }

        FsError.ReadOnly -> {
            R.string.name_error_read_only
        }

        FsError.NotFound, FsError.VolumeUnavailable, FsError.Offline, FsError.Timeout, FsError.AuthRequired -> {
            messageRes()
        }

        else -> {
            R.string.name_error_generic
        }
    }
