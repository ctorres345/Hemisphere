package io.github.ctorres345.hemisphere.feature.browser.open

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import io.github.ctorres345.hemisphere.feature.browser.BrowserMenu
import io.github.ctorres345.hemisphere.feature.browser.MenuItem
import io.github.ctorres345.hemisphere.feature.browser.R

/** What the user can say a file is, when Android does not know its type. */
enum class OpenAsType(
    internal val mimeType: String,
    @get:StringRes internal val label: Int,
    @get:DrawableRes internal val icon: Int,
) {
    Text("text/plain", R.string.open_as_text, R.drawable.ic_type_document),
    Image("image/*", R.string.open_as_image, R.drawable.ic_type_image),
    Video("video/*", R.string.open_as_video, R.drawable.ic_type_video),
    Audio("audio/*", R.string.open_as_audio, R.drawable.ic_type_audio),
    Any(ANY_TYPE, R.string.open_as_any, R.drawable.ic_type_other),
}

/** The menu that Open as in a row's menu leads to. */
@Composable
internal fun OpenAsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onChoice: (OpenAsType) -> Unit,
) {
    BrowserMenu(expanded = expanded, onDismiss = onDismiss) {
        OpenAsType.entries.forEach { type ->
            MenuItem(type.label, type.icon) {
                onDismiss()
                onChoice(type)
            }
        }
    }
}
