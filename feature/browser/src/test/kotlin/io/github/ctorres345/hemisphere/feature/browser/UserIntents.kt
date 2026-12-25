package io.github.ctorres345.hemisphere.feature.browser

import io.github.ctorres345.hemisphere.feature.browser.pane.PaneIntent

/** False for what the list reports by itself: which folders are on screen. */
internal val BrowserIntent.isFromUser: Boolean
    get() = (this as? BrowserIntent.Pane)?.intent !is PaneIntent.FoldersShown
