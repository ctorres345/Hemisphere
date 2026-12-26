package io.github.ctorres345.hemisphere.feature.browser.bookmarks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import io.github.ctorres345.hemisphere.feature.browser.BrowserIntent
import io.github.ctorres345.hemisphere.feature.browser.R
import io.github.ctorres345.hemisphere.feature.browser.rename.NameForm
import io.github.ctorres345.hemisphere.feature.browser.rename.NameFormDialog
import io.github.ctorres345.hemisphere.feature.browser.rename.NameIntent

/** Shows the dialog that names a bookmark while it is open. */
@Composable
internal fun BookmarkDialogHost(
    dialog: BookmarkDialog?,
    onIntent: (BrowserIntent) -> Unit,
) {
    if (dialog == null) return
    val onNameIntent: (NameIntent) -> Unit =
        remember(onIntent) { { onIntent(BrowserIntent.Bookmark(BookmarkIntent.Naming(it))) } }
    val form =
        NameForm(
            title = R.string.bookmark_rename,
            confirm = R.string.action_rename,
            name = dialog.name,
            selected = dialog.name.length,
            problem = dialog.problem,
        )
    key(dialog.bookmark.id) { NameFormDialog(form, onNameIntent) }
}
