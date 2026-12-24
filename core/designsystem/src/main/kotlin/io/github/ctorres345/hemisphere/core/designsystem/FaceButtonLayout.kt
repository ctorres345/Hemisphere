package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Which labels the face buttons carry. Nintendo-style pads swap A↔B and X↔Y compared with Xbox-style
 * pads (docs/design-system.md §3). `core:input` resolves the Face buttons setting (Auto, Xbox, Nintendo)
 * to one of these.
 */
enum class FaceButtonLayout { Xbox, Nintendo }

/** The labels to draw for the connected pad. A local like [LocalInputMode]; Xbox until the app provides it. */
@Suppress("ComposeCompositionLocalUsage") // App-wide, as LocalInputMode is.
val LocalFaceButtonLayout = staticCompositionLocalOf { FaceButtonLayout.Xbox }
