package io.github.ctorres345.hemisphere.feature.browser.bookmarks

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.github.ctorres345.hemisphere.feature.browser.R

@Composable
internal fun BookmarkNotice.text(): String =
    when (this) {
        is BookmarkNotice.Added -> stringResource(R.string.bookmark_added, folderName)
        is BookmarkNotice.AddedBefore -> stringResource(R.string.bookmark_added_before, folderName)
        BookmarkNotice.NotSaved -> stringResource(R.string.bookmark_not_saved)
        is BookmarkNotice.CardOut -> stringResource(R.string.bookmark_card_out_message, bookmarkName)
    }
