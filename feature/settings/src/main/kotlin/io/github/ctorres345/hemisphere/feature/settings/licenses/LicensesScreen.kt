package io.github.ctorres345.hemisphere.feature.settings.licenses

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewParameter
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSizes
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereSpacing
import io.github.ctorres345.hemisphere.core.designsystem.HemisphereTheme
import io.github.ctorres345.hemisphere.core.designsystem.LocalInputMode
import io.github.ctorres345.hemisphere.core.designsystem.SectionHeader
import io.github.ctorres345.hemisphere.core.designsystem.SettingLink
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStyle
import io.github.ctorres345.hemisphere.core.designsystem.ThemeStylePreviews
import io.github.ctorres345.hemisphere.core.designsystem.returnFocusTo
import io.github.ctorres345.hemisphere.core.model.License
import io.github.ctorres345.hemisphere.core.model.LicensedLibrary
import io.github.ctorres345.hemisphere.core.model.Licenses
import io.github.ctorres345.hemisphere.core.model.Settings
import io.github.ctorres345.hemisphere.feature.settings.R
import io.github.ctorres345.hemisphere.feature.settings.SettingsTopBar

/** The Licenses screen bound to its ViewModel. The only composable that sees the ViewModel. */
@Composable
fun LicensesRoute(
    viewModel: LicensesViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    LicensesScreen(state, viewModel::onIntent, onBack, modifier)
}

/**
 * Stateless: state in, intents out. The app's own license on top, then every library the app ships. A press
 * opens the license's text in place of the list, and Back returns to the row it came from.
 */
@Composable
fun LicensesScreen(
    state: LicensesUiState,
    onIntent: (LicensesIntent) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val texts = state.openTexts()
    BackHandler(enabled = texts != null) { onIntent(LicensesIntent.Close) }
    val list = rememberLazyListState()
    val content = remember { FocusRequester() }
    // The library whose row had focus or was opened last; null is the app's own row, where a gamepad starts.
    var lastLibrary by rememberSaveable { mutableStateOf<String?>(null) }
    val ready = state.licenses != null && state.settings != null
    BoxWithConstraints(modifier.fillMaxSize().returnFocusTo(content, enabled = ready)) {
        val wide = maxWidth >= HemisphereSizes.dualMinWidth
        Scaffold(
            topBar = {
                state.settings?.let {
                    val title = texts?.title ?: stringResource(R.string.settings_licenses)
                    SettingsTopBar(title, it, wide) { if (texts != null) onIntent(LicensesIntent.Close) else onBack() }
                }
            },
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { padding ->
            val area =
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .fillMaxSize()
                    .then(if (wide) Modifier.padding(horizontal = HemisphereSpacing.xl) else Modifier)
            when {
                !ready -> {}

                texts != null -> {
                    LicenseTexts(texts.licenses, area, content)
                }

                else -> {
                    val libraries = state.licenses.libraries
                    val lastRow = libraries.rowOf(lastLibrary)
                    val focusRow by remember(lastRow) { derivedStateOf { list.focusRow(lastRow) } }
                    val target = libraries.getOrNull(focusRow - ROWS_BEFORE_LIBRARIES)?.id
                    FocusOnStart(content) { list.reveal(lastRow) }
                    LicenseList(
                        licenses = state.licenses,
                        rowModifier = { owner ->
                            Modifier
                                .then(if (owner.libraryId == target) Modifier.focusRequester(content) else Modifier)
                                .onFocusChanged { if (it.isFocused) lastLibrary = owner.libraryId }
                        },
                        onOpen = {
                            lastLibrary = it.libraryId
                            onIntent(LicensesIntent.Open(it))
                        },
                        modifier = area,
                        state = list,
                    )
                }
            }
        }
    }
}

private data class OpenTexts(
    val title: String,
    val licenses: List<License>,
)

/** The texts of the open license, or null while the list shows. */
@Composable
private fun LicensesUiState.openTexts(): OpenTexts? {
    val all = licenses ?: return null
    return when (open) {
        null -> {
            null
        }

        LicenseOwner.App -> {
            OpenTexts(
                title = stringResource(R.string.licenses_app),
                licenses = listOf(License(stringResource(R.string.licenses_gpl), all.appLicense)),
            )
        }

        is LicenseOwner.Library -> {
            all.libraries.find { it.id == open.id }?.let { OpenTexts(it.name, it.licenses) }
        }
    }
}

/** Every row can be pressed, so a gamepad reaches each one. */
@Composable
private fun LicenseList(
    licenses: Licenses,
    rowModifier: (LicenseOwner) -> Modifier,
    onOpen: (LicenseOwner) -> Unit,
    modifier: Modifier = Modifier,
    state: LazyListState = rememberLazyListState(),
) {
    LazyColumn(modifier, state, contentPadding = PaddingValues(bottom = HemisphereSpacing.l)) {
        item(key = "app") {
            SettingLink(
                title = stringResource(R.string.licenses_app),
                hint = stringResource(R.string.licenses_app_notice),
                onClick = { onOpen(LicenseOwner.App) },
                modifier = rowModifier(LicenseOwner.App),
            )
        }
        item(key = "libraries") { SectionHeader(stringResource(R.string.licenses_libraries)) }
        items(licenses.libraries, key = { "library:${it.id}" }, contentType = { "library" }) { library ->
            val owner = LicenseOwner.Library(library.id)
            SettingLink(
                title = library.name,
                hint = library.licenses.joinToString { it.name },
                value = library.version,
                onClick = { onOpen(owner) },
                modifier = rowModifier(owner),
            )
        }
    }
}

private val LicenseOwner.libraryId get() = (this as? LicenseOwner.Library)?.id

/** The app's row and the header of the libraries. */
private const val ROWS_BEFORE_LIBRARIES = 2

/** The row of the library [id] in the list, or the app's row. */
private fun List<LicensedLibrary>.rowOf(id: String?): Int {
    val library = indexOfFirst { it.id == id }
    return if (library < 0) 0 else library + ROWS_BEFORE_LIBRARIES
}

/**
 * The row the next D-pad press lands on: [last], or the first one in view when a finger scrolled [last] away. A
 * row that is not laid out takes no focus.
 */
private fun LazyListState.focusRow(last: Int): Int {
    val visible = layoutInfo.visibleItemsInfo
    if (visible.isEmpty() || visible.any { it.index == last }) return last
    val rows = visible.filter { it.index != ROWS_BEFORE_LIBRARIES - 1 }
    return (rows.firstOrNull { it.offset >= 0 } ?: rows.firstOrNull())?.index ?: last
}

/** Scrolls to [row] unless it shows. After a rotation the list can start at a place where it does not fit. */
private suspend fun LazyListState.reveal(row: Int) {
    if (layoutInfo.visibleItemsInfo.any { it.index == row }) return
    scrollToItem(row)
    // The row takes the focus requester in the next composition.
    withFrameNanos {}
}

/** With a gamepad or a keyboard, focus starts on [target] each time its content opens, after [reveal]. */
@Composable
internal fun FocusOnStart(
    target: FocusRequester,
    reveal: suspend () -> Unit = {},
) {
    val currentReveal by rememberUpdatedState(reveal)
    val showsFocus = LocalInputMode.current.showsFocus
    LaunchedEffect(Unit) {
        withFrameNanos {}
        if (showsFocus) {
            currentReveal()
            target.requestFocus()
        }
    }
}

@Preview
@Composable
private fun LicensesPreview(
    @PreviewParameter(ThemeStylePreviews::class) style: ThemeStyle,
) {
    val apache = License("Apache License 2.0", "")
    HemisphereTheme(style = style) {
        LicensesScreen(
            state =
                LicensesUiState(
                    Licenses(
                        "",
                        listOf(LicensedLibrary("androidx.activity:activity", "Activity", "1.13.0", listOf(apache))),
                    ),
                    settings = Settings.DEFAULT,
                ),
            onIntent = {},
            onBack = {},
        )
    }
}
