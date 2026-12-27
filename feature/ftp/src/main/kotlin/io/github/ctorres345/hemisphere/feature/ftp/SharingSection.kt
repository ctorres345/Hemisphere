package io.github.ctorres345.hemisphere.feature.ftp

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.window.DialogProperties
import io.github.ctorres345.hemisphere.core.designsystem.FilledButton
import io.github.ctorres345.hemisphere.core.designsystem.FocusFillRipple
import io.github.ctorres345.hemisphere.core.designsystem.FocusRingPlacement
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereDialog
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereShapes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.OutlineButton
import io.github.ctorres345.hemisphere.core.designsystem.SectionHeader
import io.github.ctorres345.hemisphere.core.designsystem.SettingLink
import io.github.ctorres345.hemisphere.core.designsystem.SettingRow
import io.github.ctorres345.hemisphere.core.designsystem.SettingSwitch
import io.github.ctorres345.hemisphere.core.designsystem.focusRing
import io.github.ctorres345.hemisphere.core.designsystem.leavesWithUpAndDown
import io.github.ctorres345.hemisphere.core.domain.ftp.FtpSharing
import io.github.ctorres345.hemisphere.core.domain.ftp.SharedFolderName
import io.github.ctorres345.hemisphere.core.model.FtpSettings
import io.github.ctorres345.hemisphere.core.designsystem.R as DesignSystemR

/** What the user can change. All but "Allow changes" only while the server is off, since one that is on keeps them. */
@Composable
internal fun SharingSection(
    sharing: FtpSharing,
    onIntent: (FtpIntent) -> Unit,
    folder: FocusRequester,
) {
    val settings = sharing.settings
    var editsPort by rememberSaveable { mutableStateOf(false) }
    val isOff = sharing.isOff
    Column {
        SectionHeader(stringResource(R.string.ftp_section_sharing))
        OffRow(
            title = stringResource(R.string.ftp_folder),
            hint = sharing.folder?.text() ?: stringResource(R.string.ftp_folder_none),
            isOff = isOff,
            onClick = { onIntent(FtpIntent.PickFolder) },
            modifier = Modifier.focusRequester(folder),
        )
        SettingSwitch(
            title = stringResource(R.string.ftp_allow_changes),
            hint = stringResource(if (settings.allowsChanges) R.string.ftp_changes_on else R.string.ftp_changes_off),
            checked = settings.allowsChanges,
            onChange = { onIntent(FtpIntent.AllowChanges(it)) },
        )
        OffRow(
            title = stringResource(R.string.ftp_port),
            hint = settings.port.toString(),
            isOff = isOff,
            onClick = { editsPort = true },
        )
        OffRow(
            title = stringResource(R.string.ftp_new_password),
            hint = stringResource(R.string.ftp_new_password_hint),
            isOff = isOff,
            onClick = { onIntent(FtpIntent.NewPassword) },
        )
    }
    if (editsPort && isOff) {
        PortDialog(settings.port, onDismiss = { editsPort = false }) {
            editsPort = false
            onIntent(FtpIntent.PortChosen(it))
        }
    }
}

@Composable
private fun SharedFolderName.text(): String {
    val names = folderText(volume, folders)
    return if (volume == null) stringResource(R.string.ftp_folder_away, names) else names
}

/** The storage, when it is known, then the folders down to the one meant. */
@Composable
internal fun folderText(
    volume: String?,
    folders: List<String>,
): String = (listOfNotNull(volume) + folders).joinToString(stringResource(R.string.ftp_path_separator))

/** A row that opens something while the server [isOff], and else says to stop it first. */
@Composable
private fun OffRow(
    title: String,
    hint: String,
    isOff: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (isOff) {
        SettingLink(title, onClick, modifier, hint = hint)
    } else {
        SettingRow(title, modifier, hint = hint, value = stringResource(R.string.ftp_stop_to_change))
    }
}

@Composable
private fun PortDialog(
    port: Int,
    onDismiss: () -> Unit,
    onChoose: (Int) -> Unit,
) {
    var text by rememberSaveable { mutableStateOf(port.toString()) }
    val typed = text.toIntOrNull()?.takeIf { it in FtpSettings.PORTS }
    val field = remember { FocusRequester() }
    val range = stringResource(R.string.ftp_port_range, FtpSettings.PORTS.first, FtpSettings.PORTS.last)
    val label = stringResource(R.string.ftp_port)
    HemisphereDialog(
        title = label,
        onDismiss = onDismiss,
        startsOn = field,
        modifier = Modifier.padding(horizontal = HemisphereSpacing.l),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        dismissButton = { OutlineButton(stringResource(DesignSystemR.string.designsystem_cancel), onDismiss) },
        confirmButton = {
            FilledButton(stringResource(R.string.ftp_save), { typed?.let(onChoose) }, enabled = typed != null)
        },
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { new -> text = new.filter { it in '0'..'9' }.take(MAX_DIGITS) },
            isError = typed == null,
            singleLine = true,
            textStyle = HemisphereTheme.typography.body,
            shape = HemisphereShapes.row,
            supportingText = { Text(range, style = HemisphereTheme.typography.meta) },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { typed?.let(onChoose) }),
            modifier =
                Modifier
                    .fillMaxWidth()
                    .focusRequester(field)
                    .leavesWithUpAndDown()
                    .focusRing(placement = FocusRingPlacement.Outside)
                    .semantics { contentDescription = label },
        )
    }
}

private const val MAX_DIGITS = 5
