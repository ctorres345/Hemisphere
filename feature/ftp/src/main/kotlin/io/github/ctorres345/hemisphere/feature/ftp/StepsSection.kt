package io.github.ctorres345.hemisphere.feature.ftp

import androidx.annotation.StringRes
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.core.designsystem.SectionHeader
import io.github.ctorres345.hemisphere.core.designsystem.SettingRow
import io.github.ctorres345.hemisphere.core.designsystem.focusRing

/** How to connect, for each kind of computer. Nothing here is pressed; a gamepad stops on each to read and scroll. */
@Composable
internal fun StepsSection() {
    Column {
        SectionHeader(stringResource(R.string.ftp_section_steps))
        Steps(R.string.ftp_windows, R.string.ftp_windows_steps)
        Steps(R.string.ftp_mac, R.string.ftp_mac_steps)
        Steps(R.string.ftp_linux, R.string.ftp_linux_steps)
    }
}

@Composable
private fun Steps(
    @StringRes system: Int,
    @StringRes steps: Int,
) {
    SettingRow(
        title = stringResource(system),
        hint = stringResource(steps),
        modifier = Modifier.focusRing(fill = true).focusable(),
    )
}
