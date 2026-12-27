package io.github.ctorres345.hemisphere.feature.ftp

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.OutlineButton
import io.github.ctorres345.hemisphere.core.designsystem.SectionHeader
import io.github.ctorres345.hemisphere.core.designsystem.SettingRow
import io.github.ctorres345.hemisphere.core.model.FTP_USER_NAME
import io.github.ctorres345.hemisphere.core.model.FtpServerState

/** What the user types on the computer, large, each with Copy. The password is hidden until asked for. */
@Composable
internal fun ConnectSection(
    on: FtpServerState.On,
    password: ShownPassword?,
    onIntent: (FtpIntent) -> Unit,
) {
    val copy = rememberCopy(onIntent)
    Column {
        SectionHeader(stringResource(R.string.ftp_section_connect))
        LargeRow(stringResource(R.string.ftp_address), on.url) {
            CopyButton(stringResource(R.string.ftp_copy_address)) { copy(on.url, false) }
        }
        LargeRow(stringResource(R.string.ftp_user_name), FTP_USER_NAME) {
            CopyButton(stringResource(R.string.ftp_copy_user_name)) { copy(FTP_USER_NAME, false) }
        }
        val shown = password != null
        LargeRow(
            label = stringResource(R.string.ftp_password),
            value = password?.text ?: HIDDEN,
            valueLabel = if (password?.text == null) stringResource(R.string.ftp_password_hidden) else null,
        ) {
            val label = stringResource(if (shown) R.string.ftp_hide_password else R.string.ftp_show_password)
            OutlineButton(
                text = stringResource(if (shown) R.string.ftp_hide else R.string.ftp_show),
                onClick = { onIntent(FtpIntent.ShowPassword(!shown)) },
                modifier = Modifier.semantics { contentDescription = label },
            )
            CopyButton(stringResource(R.string.ftp_copy_password)) { onIntent(FtpIntent.CopyPassword) }
        }
        val clients = on.clients.distinct()
        SettingRow(
            title = stringResource(R.string.ftp_clients),
            hint = if (clients.isEmpty()) stringResource(R.string.ftp_no_clients) else clients.joinToString(),
        )
    }
}

@Composable
private fun CopyButton(
    label: String,
    onClick: () -> Unit,
) {
    OutlineButton(
        text = stringResource(R.string.ftp_copy),
        onClick = onClick,
        modifier = Modifier.semantics { contentDescription = label },
    )
}

/** [valueLabel] is what TalkBack reads in place of [value]. */
@Composable
private fun LargeRow(
    label: String,
    value: String,
    valueLabel: String? = null,
    buttons: @Composable () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                // In line with the setting rows below.
                .padding(horizontal = HemisphereSpacing.xs)
                .heightIn(min = HemisphereSizes.settingRow)
                .padding(horizontal = HemisphereSpacing.m, vertical = HemisphereSpacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(HemisphereSpacing.s),
    ) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}) {
            Text(label, style = HemisphereTheme.typography.meta, color = HemisphereTheme.colors.textSecondary)
            Text(
                text = value,
                style = HemisphereTheme.typography.title,
                color = HemisphereTheme.colors.textPrimary,
                modifier =
                    if (valueLabel == null) Modifier else Modifier.semantics { contentDescription = valueLabel },
            )
        }
        buttons()
    }
}

/** As long as a password, so the row keeps its size. */
private const val HIDDEN = "••••••••••••"
