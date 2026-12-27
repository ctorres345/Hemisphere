package io.github.ctorres345.hemisphere.core.designsystem

import androidx.compose.ui.unit.Dp

/**
 * The spacing scale from `tokens/base.json` (design-system §7), a 4dp grid. UI code uses these,
 * never `dp` literals.
 */
object HemisphereSpacing {
    val xs: Dp = ThemeTokens.spaceXs
    val s: Dp = ThemeTokens.spaceS
    val m: Dp = ThemeTokens.spaceM
    val l: Dp = ThemeTokens.spaceL
    val xl: Dp = ThemeTokens.spaceXl
    val xxl: Dp = ThemeTokens.spaceXxl
}

/** Row heights per density, from `tokens/base.json` (docs/design-system.md §7). */
object HemisphereRowHeight {
    val comfortable: Dp = ThemeTokens.rowComfortable
    val default: Dp = ThemeTokens.rowDefault
    val compact: Dp = ThemeTokens.rowCompact
}

/** Component sizes from `tokens/base.json`. */
object HemisphereSizes {
    /** The top app bar in touch mode (prototype `.appbar`). */
    val appBar: Dp = ThemeTokens.sizeAppBar

    /** The Dual layout's top bar above both panes (prototype `.topbar`). */
    val topBar: Dp = ThemeTokens.sizeTopBar

    /** The outline of buttons and fields (prototype `.btn`). */
    val border: Dp = ThemeTokens.sizeBorder

    /** The gamepad focus ring's stroke (prototype `.gf`). */
    val focusRing: Dp = ThemeTokens.sizeFocusRing

    /** The gap between a filled control and its focus ring (prototype `outline-offset: 2px`). */
    val focusRingGap: Dp = ThemeTokens.sizeFocusRingGap

    /** The button-hint footer's height (prototype `.hints`). */
    val hintFooter: Dp = ThemeTokens.sizeHintFooter

    /** One button glyph in the hint footer (prototype `.gl`). */
    val hintGlyph: Dp = ThemeTokens.sizeHintGlyph

    /** The outline of a hint glyph (prototype `.gl` border). */
    val hintGlyphBorder: Dp = ThemeTokens.sizeHintGlyphBorder

    /** Window width from which Auto shows two panes; narrower windows use phone spacing. */
    val dualMinWidth: Dp = ThemeTokens.sizeDualMinWidth

    /** The accent bar on top of the active pane's header in Dual (prototype `.pane.active .phead::before`). */
    val activePaneBar: Dp = ThemeTokens.sizeActivePaneBar

    /** A row's selection check while selecting (prototype `.chk`). */
    val selectionCheck: Dp = ThemeTokens.sizeSelectionCheck

    /** The outline of an unselected row's check (prototype `.chk` border). */
    val selectionCheckBorder: Dp = ThemeTokens.sizeSelectionCheckBorder

    /** The check mark inside a selected row's check (prototype `.chk svg`). */
    val checkGlyph: Dp = ThemeTokens.sizeCheckGlyph

    /** The active pane's selection header in Dual (prototype `.psel`). */
    val selectionBar: Dp = ThemeTokens.sizeSelectionBar

    /** A button in the Dual selection header (prototype `.psel .btn`). */
    val selectionButton: Dp = ThemeTokens.sizeSelectionButton

    /** An icon inside a text button (prototype `.btn svg`). */
    val buttonIcon: Dp = ThemeTokens.sizeButtonIcon

    /** The lock on a folder Android keeps private, where the item count would be (prototype `.lock`). */
    val lockIcon: Dp = ThemeTokens.sizeLockIcon

    /** The room for a row's file icon, and a preview's size there, in touch mode and in gamepad rows. */
    val fileTile: Dp = ThemeTokens.sizeFileTile
    val fileTileGamepad: Dp = ThemeTokens.sizeFileTileGamepad

    /** A row's file icon in touch mode, and in gamepad rows. */
    val fileIcon: Dp = ThemeTokens.sizeFileIcon
    val fileIconGamepad: Dp = ThemeTokens.sizeFileIconGamepad

    /** The narrowest tile of a grid: as many fit side by side as the width has room for, from 2 to 6. */
    val gridTile: Dp = ThemeTokens.sizeGridTile

    /** The file icon in a grid's tile. */
    val gridIcon: Dp = ThemeTokens.sizeGridIcon

    /** The size a preview is read at for a grid, whose tiles are about as wide. */
    val gridPreview: Dp = ThemeTokens.sizeGridPreview

    /** The breadcrumb row with a gamepad; in touch mode it is a full row high (prototype `.crumbs`). */
    val crumbBarGamepad: Dp = ThemeTokens.sizeCrumbBarGamepad

    /** The gap between a breadcrumb and the separator beside it (prototype `.crumbs`). */
    val crumbGap: Dp = ThemeTokens.sizeCrumbGap

    /** The space above and below a breadcrumb's name (prototype `.crumb`). */
    val crumbPadding: Dp = ThemeTokens.sizeCrumbPadding

    /** The snackbar's least height (prototype `.snack`). */
    val snackbar: Dp = ThemeTokens.sizeSnackbar

    /** One action in the phone's selection action bar (prototype `.act`). */
    val actionMinWidth: Dp = ThemeTokens.sizeActionMinWidth

    /** The narrowest Dual pane whose selection header labels Copy and Move; below it they are icons only. */
    val selectionLabelsMinWidth: Dp = ThemeTokens.sizeSelectionLabelsMinWidth

    /** Minimum height of a Settings row (prototype `.set-row`). */
    val settingRow: Dp = ThemeTokens.sizeSettingRow

    /** A choice chip in a Settings section (prototype `.segs .chip`). */
    val settingChip: Dp = ThemeTokens.sizeSettingChip

    /** A pane's tab row with a gamepad; in touch mode it is a full row high (prototype `.tabs`). */
    val tabBar: Dp = ThemeTokens.sizeTabBar

    /** A tab, and the buttons to close one and open one (prototype `.tabs .chip`). */
    val tabChip: Dp = ThemeTokens.sizeTabChip

    /** The longest a folder's name gets on its tab before its middle is cut. */
    val tabNameMaxWidth: Dp = ThemeTokens.sizeTabNameMaxWidth

    /** The touch target of an accent swatch (prototype `.sw`). */
    val swatch: Dp = ThemeTokens.sizeSwatch

    /** The colored dot inside an accent swatch (prototype `.sw::before`). */
    val swatchDot: Dp = ThemeTokens.sizeSwatchDot

    /** The ring around the selected accent swatch (prototype `.sw[aria-checked]::after`). */
    val swatchRing: Dp = ThemeTokens.sizeSwatchRing

    /** The Places drawer's width, and the expanded rail's in Dual (prototype `.drawer`). */
    val drawer: Dp = ThemeTokens.sizeDrawer

    /** The collapsed Places rail's width in Dual (prototype `.rail`). */
    val rail: Dp = ThemeTokens.sizeRail

    /** An icon in the Places rail (prototype `.rail-i svg`). */
    val railIcon: Dp = ThemeTokens.sizeRailIcon

    /** An icon in the Places drawer (prototype `.menu-i svg`). */
    val placeIcon: Dp = ThemeTokens.sizePlaceIcon

    /** The gap between the Places drawer's rows (prototype `.drawer`). */
    val placeGap: Dp = ThemeTokens.sizePlaceGap

    /** Height of the job progress chip (prototype .chip). */
    val queueChip: Dp = ThemeTokens.sizeQueueChip

    /** Width of the progress bar in the job progress chip (prototype .qchip .bar). */
    val queueChipBarWidth: Dp = ThemeTokens.sizeQueueChipBarWidth

    /** Height of the progress bar in the job progress chip (prototype .qchip .bar). */
    val queueChipBar: Dp = ThemeTokens.sizeQueueChipBar

    /** Height of a job's progress bar in the queue sheet (prototype .prog). */
    val queueProgress: Dp = ThemeTokens.sizeQueueProgress

    /** Least width of a menu (prototype .menu). */
    val menuMinWidth: Dp = ThemeTokens.sizeMenuMinWidth

    /** Width of a sheet on a handheld, where it is a centered dialog (prototype .dev[data-d=handheld] .sheet). */
    val sheetWidth: Dp = ThemeTokens.sizeSheetWidth

    /** Width of the handle on top of a phone's bottom sheet (prototype .grab). */
    val sheetGrabWidth: Dp = ThemeTokens.sizeSheetGrabWidth

    /** Height of the handle on top of a phone's bottom sheet (prototype .grab). */
    val sheetGrab: Dp = ThemeTokens.sizeSheetGrab

    /** The clipboard tray's least height (prototype .tray). */
    val clipboardTray: Dp = ThemeTokens.sizeClipboardTray

    /** Height of a text button (prototype .btn). */
    val button: Dp = ThemeTokens.sizeButton

    /** The box of a checkbox row (prototype .box). */
    val checkbox: Dp = ThemeTokens.sizeCheckbox

    /** The gap between the lines of a card in the conflict sheet (prototype .cmp > div). */
    val compareGap: Dp = ThemeTokens.sizeCompareGap

    /** The icon before Newer or Larger in the conflict sheet (prototype .cmp .tag svg). */
    val compareIcon: Dp = ThemeTokens.sizeCompareIcon
}
