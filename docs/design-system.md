# Hemisphere design system — v0 spec

Status: draft from the design grill on 2026-11-16. Store name: **Hemisphere Explorer**.

Hemisphere is an open-source Android file manager. It aims to cover what Solid Explorer and
MiXplorer do, with a better UI and first-class support for Android gaming handhelds.

> Two halves, one mind: one pane on a phone, two on a handheld.

**Prototype**: [`docs/prototype/index.html`](prototype/index.html) (HEM-3). Open it in a browser. It shows
the key screens in light, dark and AMOLED, with touch and gamepad focus, and lists the values for each
screen. Once approved, it is the visual spec for UI tickets (`prototype-fidelity`). Its surface, text,
border, semantic, accent and file-type colors match the token files in [`tokens/`](../tokens/) (HEM-6). The scrim
alphas in it are still provisional. Its Dual top bar, plain folder rows and pane headers are older than HEM-128:
there sections 7, 9 and 13 win. Its font (Inter), its file icons
and its Settings are older than HEM-155: there sections 5, 6 and 13 win.

**Tokens**: [`tokens/`](../tokens/) is the source of truth for every color, spacing, shape and type value
in sections 5 to 7 (W3C Design Tokens format). Where this document and a token file differ, the token
file wins. `tools/contrast/check_contrast.py` checks every theme × accent combination in CI.

---

## 1. Platform and stack

| Decision | Value |
|---|---|
| Platform | Android only |
| Language and UI | Kotlin + Jetpack Compose |
| minSdk | 26 |
| Components | Material 3 components under our own token layer (must not look like stock Material) |
| App license | GPLv3 (can reuse code from Material Files and Amaze) |
| Tokens and docs license | MIT |

Note: MiXplorer is closed source. Don't copy its code or exact UI.

---

## 2. Layout model: Single and Dual

```
Layout mode: [ Auto ] [ Single ] [ Dual ]

Auto:  window width ≥ 600dp → Dual
       window width <  600dp → Single
```

- Auto uses the Compose window size class.
- Each device can pin a mode, separately for **portrait** and **landscape**.
- The pin is stored per device, so one backup restores correctly on a phone and on a handheld.
- A toggle switches the mode, in the app bar in Single and in the rail, above Settings, in Dual; on gamepad it's the Select button.
- In Dual, each pane has its own view mode, tabs, and back stack.
- Settings, its licenses screen and Trash follow the layout pin too: their app bar is the Single or the Dual one
  by this same rule. The side margins of Settings and the licenses follow the window width alone.

---

## 3. Input model

Touch and gamepad/D-pad are equal, first-class input methods.

### Default gamepad mapping (remappable)

| Button | Action |
|---|---|
| Ⓐ | Open, when it is let go |
| Ⓑ | Leave selection, else back (same as system back) |
| Ⓧ | Context menu |
| Ⓨ | Toggle selection (hold + D-pad: range) |
| L1 / R1 | Switch pane |
| L2 / R2 | Previous / next tab |
| Right stick | Page up / down |
| Start | The job queue |
| Select | Layout mode |

Buttons bind to Android `KEYCODE_BUTTON_*` codes. The right stick and analog triggers arrive as
`MotionEvent` axes (`AXIS_Z`/`AXIS_RZ`, `AXIS_LTRIGGER`/`AXIS_RTRIGGER` or `AXIS_BRAKE`/`AXIS_GAS`),
so they bind by axis with a threshold, falling back to `KEYCODE_BUTTON_L2`/`R2` where a device
sends keys.

- After a touch nothing has the focus. The next Ⓐ, Ⓧ or Ⓨ only brings it back; every other button acts at once.
- L1 and R1 put the focus on the row that had it last in that pane. They do nothing in Single.
- A page is the rows in view less one, and the focus moves as far.
- In a menu, dialog or sheet only the D-pad, Ⓐ and Ⓑ act.
- While the on-screen keyboard shows, Ⓑ only hides it, as system Back does.

Handhelds differ in face-button layout, so a **Face buttons** setting (Auto / Xbox / Nintendo)
swaps A↔B and X↔Y, and the hint footer glyphs follow it. Android doesn't report the layout, so
Auto is a heuristic: a known-device table keyed by `InputDevice` vendor/product ID or
`Build.MODEL`, defaulting to Xbox.

### Input-aware UI

- The app tracks the **last input used**. A touch counts when the finger lifts, so rows never move under it.
  - Touch (touch screen, mouse, stylus): hide the focus ring and button hints, use touch density.
  - Gamepad: show the focus ring and the button-hint footer, use compact density.
  - Keyboard (a hardware keyboard: a device with an alphabetic layout and no gamepad or joystick):
    show the focus ring and the focused row's fill, hide the button hints, use touch density. Only
    navigation keys (arrows, Tab, Enter, Escape) switch to it, so typing a name changes nothing.
    A D-pad device stays Gamepad.
- **Focus ring**: always visible in gamepad and keyboard mode, in every theme × accent combination.
- **Active pane**: an accent bar at the top of the pane header. The inactive pane steps its text
  down one token (`text.primary` → `text.secondary`, `text.secondary` → `text.tertiary`) instead
  of using opacity, and those pairs are in the contrast matrix. On a selected row (`accent.tint`)
  the inactive pane steps only the name down; size and date stay `text.secondary`, because
  `text.tertiary` is too faint on the tint (below 4.5:1 in every theme: about 4.1:1 in Light,
  3.5 to 3.8:1 in Dark and AMOLED). `border.strong` is never drawn on the tint either (under 3:1 there):
  a control on a selected row uses the accent fill for its boundary.
- **Button-hint footer**: `Ⓐ Open  Ⓑ Back  Ⓧ Menu  Ⓨ Mark  L1/R1 Pane`. Ⓨ is labeled "Mark" so it can't
  be confused with the physical Select button (layout mode). While rows are selected Ⓑ reads "Clear". A
  folder without rows (empty, or locked as in §13) shows only `Ⓐ Choose` and `Ⓑ Back`. In Single the end
  of the footer reads `Select Dual` in place of the pane hint.

---

## 4. Visual direction

**Direction A, calm utility.** Neutral surfaces, one accent, dense rows, borders instead of shadows.
Color shows meaning (selection, focus, file type, danger) and is never decoration.

Follow-up: before v1, run a polish pass (`/via audit`, `ai-design-fix`) on real screens to
remove anything that looks generated.

---

## 5. Color

### Themes

| Theme | Use |
|---|---|
| Light | Default when the system is light |
| Dark | Default when the system is dark |
| AMOLED | True black `#000000` canvas for OLED phones and handhelds |

### Surfaces (3 elevation steps + border)

| Token | Light | Dark | AMOLED |
|---|---|---|---|
| `surface.canvas` | `#F7F7F8` | `#111214` | `#000000` |
| `surface.raised` | `#FFFFFF` | `#18191C` | `#0B0B0C` |
| `surface.overlay` | `#FFFFFF` | `#202226` | `#141416` |
| `surface.control` | `#E6E7EA` | `#36393F` | `#2A2C31` |
| `border.default` | `#E3E4E7` | `#26282C` | `#1E1F22` |
| `text.primary` | `#16171A` | `#E9E9EB` | `#E9E9EB` |
| `text.secondary` | `#5E6168` | `#A3A5AA` | `#A3A5AA` |
| `text.tertiary` | `#6E7075` | `#898B90` | `#7E8085` |
| `border.strong` | `#8A8C91` | `#6C6E73` | `#626469` |

The values come from `tokens/color.light.json`, `tokens/color.dark.json` and
`tokens/color.amoled.json`, and pass the contrast check in CI (section 11).

- `surface.control` is the fill of a gray button (section 13, Buttons), which sits on any of the surfaces above. Text on
  it, also in `danger` and `warning`, is ≥ 4.5:1. Its edge is not checked, as the button is known by its text.
- `border.default` is decorative only (row dividers, pane split). Anything whose boundary is the
  only way to see it (text fields, checkboxes, toggles) uses `border.strong` at ≥ 3:1 against its
  surface (WCAG 1.4.11).

### Accent

- Users pick **1 of 8 curated accents**: blue, teal, green, amber, orange, red, pink, violet.
- Each accent defines `accent.fill`, `accent.onFill`, `accent.tint`, `accent.focus`, and `accent.text`
  for all three themes.
- 3 themes × 8 accents = **24 combinations**, all checked for contrast in CI.

| Role | Use | Contrast rule |
|---|---|---|
| `accent.fill` | FAB, primary button, switch on, progress of a running task, active-pane bar | ≥ 3:1 on every surface |
| `accent.onFill` | Text and icons on `accent.fill` | ≥ 4.5:1 on `accent.fill` |
| `accent.tint` | Selected rows and chips: `accent.fill` mixed into `surface.raised` (12% Light, 18% Dark, 20% AMOLED) | `text.primary` and `text.secondary` ≥ 4.5:1 on it |
| `accent.focus` | Gamepad focus ring | ≥ 3:1 on every surface and on `accent.tint` |
| `accent.text` | Accent-colored text and links | ≥ 4.5:1 on every surface and on `accent.tint` |

All 8 accents have the same perceived brightness (OKLCH lightness) within a theme, so none looks
heavier than the others. Red, amber and green sit a little away from `danger`, `warning` and `success`
in hue. The contrast check keeps every accent's fill, text and focus at least 5° of OKLCh hue and an
OKLab ΔE of 0.02 from each status color, so no accent becomes a copy of one (HEM-26). Today's closest
pair is red and `danger` in Dark and AMOLED, about 13° apart. `accent.focus` and `accent.text` are aliases of `accent.fill` (`{color.accent.<name>.fill}`)
for every accent today.

Final `accent.fill` values (HEM-6). `accent.onFill` is `#FFFFFF` in Light and a dark shade of the
same hue in Dark and AMOLED; the token files hold every role.

| Accent | Light | Dark and AMOLED |
|---|---|---|
| blue | `#2E5FD6` | `#80A9FE` |
| teal | `#03736F` | `#65BCB7` |
| green | `#3A7400` | `#87BD68` |
| amber | `#816304` | `#C8A752` |
| orange | `#A94B03` | `#EF8E5A` |
| red | `#BD2D51` | `#FB7E91` |
| pink | `#B0377B` | `#ED82B8` |
| violet | `#734ECF` | `#AD98FE` |
- **Material You** (wallpaper color) is an optional toggle, off by default, available on Android 12+
  (API 31) and hidden below. Its color is checked at runtime, and if it fails contrast the nearest
  curated accent is used instead.
- The accent is used only for selection, focus, the active pane, and the one primary action.

### Semantic colors (independent of the accent)

| Role | Use | Light | Dark and AMOLED |
|---|---|---|---|
| `danger` | Permanent delete, errors | `#B3261E` | `#F2827A` |
| `warning` | Low storage, root warnings | `#8A5300` | `#E5A440` |
| `success` | Operation finished | `#2E7D4F` | `#6CC18F` |

Each is ≥ 4.5:1 on every surface, since it also colors the label text.

Semantic states never rely on color alone: they always carry an icon and a text label. Selection
always shows a check mark. So a red, green, or amber accent can't be mistaken for danger, success,
or warning.

### File-type colors (icons only, muted, fixed in v1)

| Type | Light | Dark and AMOLED |
|---|---|---|
| folder | `#5B6B8C` | `#8D9CC0` |
| image | `#2F7D6B` | `#6BBFA9` |
| video | `#8A4FA0` | `#C08AD6` |
| audio | `#A0522D` | `#E0956A` |
| archive | `#8C6A1F` | `#D4B060` |
| apk | `#4F7F2F` | `#93C46E` |
| rom | `#B03A5B` | `#E58AA5` |
| document | `#3D6FA3` | `#85AEDB` |
| code | `#5A5F6B` | `#A3A8B3` |
| other | `#6E7075` | `#898B90` |

`rom` covers game and disc images (`.iso` too). The type comes from the end of the file's name.

In a row the icon is a solid shape straight on the screen, with no tile, so the type is told by its outline first and its
color second (HEM-155, which replaced the tiles of HEM-128). A grid's square is a tile of the type's color: 15% of it
mixed into `surface.raised`. The icon is ≥ 3:1 on every surface, on a selected row and on its tile, and in the contrast
matrix. The icons keep their colors in the inactive pane.

---

## 6. Typography

| Token | Size | Weight | Use |
|---|---|---|---|
| `title` | 20sp | 500 | Screen and dialog titles, section titles in Settings and Share over Wi-Fi, the folder name in a Dual pane's header |
| `heading` | 16sp | 500 | Section labels, empty states |
| `body` | 14sp | 400 | File names |
| `meta` | 12sp | 400 | Size, date, counts (tabular numbers), gamepad button hints |
| `caption` | 11sp | 400 | Badges |

- **Atkinson Hyperlegible Next** (variable, OFL, in `core:designsystem`) for all UI, with `tnum` on numbers (HEM-155). It
  keeps look-alikes such as `0 O` and `1 l I` apart, which file names need. It has no Cyrillic, Greek or Asian letters:
  Android shows those in the system font.
- **JetBrains Mono** (OFL) only for permissions, hashes, and paths in the editor.
- Two weights only: 400 and 500.
- All sizes in `sp`, so they respect the system font size.
- Long filenames are cut in the **middle**: `super_mario_wor…(USA).zip`.

---

## 7. Spacing, shape, density

```
space:  4 · 8 · 12 · 16 · 24 · 32   (4dp grid)
radius: 4 chips, badges · 6 previews, grid tiles, segments · 8 focused rows, inputs · 12 sheets, dialogs
```

| Density | Row | Default for | Content |
|---|---|---|---|
| Comfortable | 56dp | Opt-in | Two lines: name / size · date |
| Default | 48dp | Touch | One line + size or count on the right |
| Compact | 40dp | Gamepad | One line, smaller icon |

A row's icon is 26dp in a 32dp space in touch mode, and 23dp in 28dp in gamepad mode; a preview fills that space. Rows have
no dividers: the icons keep them apart.

Touch targets never go below 48dp in touch mode.

---

## 8. View modes

| View | Content |
|---|---|
| List | Dense rows; sortable columns (name · size · date) on wide screens |
| Grid | Tiles with a preview or the type's icon, 3–6 columns by width; 2 in a pane too narrow for 3 |
| Gallery | Large thumbnails; default for DCIM, Pictures, and Movies |

- The view is **remembered per folder**, falling back to the global default.
- In Dual, each pane has its own view.
- List and Grid are built (HEM-146). Search results always show as a list, since each names its folder.

---

## 9. Navigation structure

```
PHONE (Single)                         HANDHELD (Dual)
┌──────────────────────┐               ┌──┬───────────────┬───────────────┐
│ ☰  Internal  ⌕  ⋮    │               │▣ │ [Int][ROMs]+  │ [SD]+         │
│ / › Download › ROMs  │               │⟲ │ / › Download  │ / › ROMs › GBA│
│ ─ file rows ───────  │               │★ │ ─ rows ─────  │ ─ rows ─────  │
│                  (+) │               │⚙ │               │               │
└──────────────────────┘               └──┴───────────────┴───────────────┘
```

| Piece | Behavior |
|---|---|
| Places | A drawer on phone; a collapsible 56dp icon rail in Dual that you reach with the D-pad. The rail expands over the panes to show names and free space, on gamepad or keyboard focus or on a first tap; the next tap opens the place. When a gamepad takes over from a tap that opened it, focus goes into the rail, and Ⓑ closes it and gives focus back to the pane. It belongs to the Browser: Settings and Trash show Back in its place. A storage the app has no access to shows a lock and "Grant access to …" instead of its name; for internal storage that opens the system's file access page. Under the storage come the bookmarks (star icon) and the common folders that exist (Download, Documents, Pictures, DCIM, Movies, Music; one with a bookmark shows only as that). The rail has Trash and Share over Wi-Fi before them, so they stay in view. The row of the folder open in the active pane is tinted, else that of its storage |
| Bookmarks | "Add to bookmarks" is in a folder's menu and in the More menu, except at the root of a storage. A bookmark's row ends in a ⋮ button for Rename and Remove bookmark; a long-press or Ⓧ opens that menu too. One whose card is out is dimmed (`text.tertiary`) and says "Card not in"; choosing it says so in a message. One the app has no access to is dimmed and asks for the grant. One whose folder is gone opens on "This folder no longer exists." with Retry and Remove bookmark |
| Breadcrumbs | Per pane: the folders above the open one, never its own name, which is the title. They scroll sideways; tap to jump; long-press to copy the whole path. In Single the line ends with the number of items; in Dual it is the small line of the pane's header. At the root of a storage it says what storage it is |
| Pane header | Dual only, and there is no bar above the panes. A small line with the folders above the open one, over the folder's name in `title` with how many items it holds beside it ("8 items"), then the search, sort and More buttons. At the root of a storage the small line says what it is: "This device" over "Internal storage". No count while the folder is still being read, or cannot be |
| Tabs | Per pane, compact chips, up to 8, in a row above the header (Dual) or the breadcrumbs (Single). With one tab there is no row. A chip has the storage's icon and the open folder's name; the one shown is filled and has a ✕, and the row ends in a + for New tab, which opens at the root of the storage. "Open in new tab" is first in a folder's menu; New tab and Close tab are in the More menu too. L2/R2 switch, and go round at the ends. A closed tab makes way for the one after it, or the one before the last. While selecting in Dual, the selection takes the row's place |
| Back stack | One per tab; system back follows the active tab |
| Search | Scoped to the current folder and all below it; a chip widens it to all storage (§13) |

---

## 10. Selection, clipboard, and operations

| Input | Start | Range | End |
|---|---|---|---|
| Touch | Long-press | Long-press a second item | Back / ✕ |
| Gamepad | Ⓨ | Hold Ⓨ + D-pad (a direction starts the range at once) | Ⓑ |

- The selection header shows **"3 selected"**, and the size ("1.2 GB") on its own at the end, before Select all. There is
  no size when a folder is selected, or in a Dual pane under 400dp.
- Action bar: at the bottom on phone, in the active pane's header in Dual.
- **Dual**: one-step **Copy → other pane** and **Move → other pane**, without the clipboard. A snackbar
  confirms it with the target: "Copying 2 items to Music".
- **Single**: Copy or Move puts items in the **clipboard tray**, which stays at the bottom across
  tabs and places: `⧉ Copy 3 items  [Paste here]  ✕`, with "1.2 GB from ROMs" under it (section 13).
- Drag and drop between panes on touch.
- **Facts are not joined with middle dots** (HEM-156). Each has its own place: at the start, in the middle or at the end
  of its line, or in its own column. So one that changes moves nothing beside it.
- **Conflicts**: one sheet with Keep both / Replace / Skip + "apply to all", comparing size
  and date in a table (section 13). It opens from the chip, from Answer in the queue sheet and from Answer in the
  notification. The next question of the job just answered takes its place; no other question opens by
  itself. Only the choices the conflict offers have a button; Keep both is the primary one and has the first
  focus. Each says what it does under its name: what Keep both adds to the name, where Replace puts the old file (in
  `danger` where there is no Trash), and what Skip leaves out. "Do the same for all remaining conflicts" starts unticked, as the job does not know
  how many are left. Closing the sheet leaves the job waiting and shows the queue sheet.
- **Queue**: copy and move run in the background, with a progress chip (tap it to see the list, pause, or
  cancel) and a system notification. The chip has its own row above every screen, at the end, while a job is
  queued, running, paused or waiting; it covers nothing. After a failure the chip stays, also when no job is
  left and after the app restarts, until the user has opened and closed the list, or cleared it. Then it
  says "1 failed" and why ("There is not enough space.") in `danger` on `surface.control`, on two lines if it
  must. The reason is left out when the failures do not share a known one. Next to active jobs it adds "1
  failed" after how far they are. How many are active ("2 tasks") is said when there is more than one. A job that did only some of its items counts as failed too; the list says "2 items
  failed" and why. A move that copied files but could not delete the originals says "2 originals not
  deleted" and why instead, in `warning`, as nothing is lost. When items failed too, the chip counts the job
  as failed, and the list and TalkBack say both. The list is a bottom sheet on a phone and a centered 520dp
  dialog on a handheld. While a job waits for an answer the chip says "Waiting for your answer" in place of the
  percent, and opens that question over the list. A job that needs the user says so in words with an icon:
  "Waiting for your answer", "Needs this card", "Not enough space". Finished jobs stay under "Done" until
  cleared. The app calls a job a "file task".
- **Trash**: delete goes to Trash (30-day retention, adjustable). Each writable volume (internal,
  SD card, USB OTG) has its own hidden trash folder, so trashing is a rename, never a cross-volume
  copy. Where that isn't possible (read-only or SAF-limited volumes, network shares), delete is
  permanent: the dialog says so, uses `danger`, and offers no Undo. Elsewhere a snackbar offers
  Undo for delete, move, and rename.

---

## 11. Source of truth and tooling

```
tokens/*.json  (W3C Design Tokens format)
      ├──► generated Kotlin: HemisphereTheme
      ├──► debug component catalog + @Previews
      │      └──► Roborazzi screenshot tests:
      │           component × {light, dark, amoled} × {phone, handheld} × {touch, gamepad}
      ├──► CI contrast check: 24 theme × accent combinations (WCAG AA; focus ring ≥ 3:1)
      └──► docs site on GitHub Pages
```

The `hemisphere.design.tokens` Gradle plugin turns the token files into `ThemeTokens.kt` in
`core:designsystem` on every build (`build-logic/convention/src/main/kotlin/ThemeTokensCodegen.kt`),
so the app cannot drift from the tokens: edit the JSON, never the generated file. UI code reads
`HemisphereTheme.colors`, `HemisphereTheme.typography`, `HemisphereSpacing`, `HemisphereRowHeight` and
`HemisphereShapes`; detekt rejects `Color(...)`, `dp` and `sp` outside `core:designsystem`.

The contrast check is `tools/contrast/check_contrast.py` (Python standard library). Run it with
`python3 tools/contrast/check_contrast.py`; its tests run with
`python3 -m unittest discover -s tools/contrast`. The `tokens` workflow runs both on PRs that touch
`tokens/`, `tools/contrast/`, this file or the prototype; the tests also fail when the accent table here
or the prototype's colors no longer match the tokens. The check exits 1 when a pair fails and 2 when a token is missing or not a
`#RRGGBB` color.

No Figma for now. Throwaway HTML mockups are fine for exploring.

---

## 12. Release scope (the design system covers all of it now)

| Release | Features |
|---|---|
| **v1: local** | Internal storage, SD card, USB OTG · Single/Dual + tabs · List/Grid/Gallery · selection, queue, Trash · search · bookmarks · archives (zip/7z/tar create; rar extract) · image viewer · text editor · properties (permissions, hashes) · themes and accents · full gamepad support |
| **v1.x: network** | SMB, SFTP, FTP, WebDAV · storage analyzer · app manager (APK backup and install) |
| **v2: power** | Cloud (Drive, Dropbox, OneDrive) · root · encrypted folders · media player · plugins |

---

## 13. Component inventory (to design)

**Shell**: app bar · places drawer · places rail · pane header with breadcrumbs · tab chips ·
layout-mode toggle · button-hint footer

**Content**: file row (3 densities) · grid tile · gallery tile · column header (sortable) ·
empty state · loading skeleton · error state · locked folder row · locked folder state

**File row** (HEM-128): the selection check while selecting, the icon (§5, §7), the name, then a file's size
or how many items a folder holds ("24 items"). A folder is counted when its row is on screen, so the count can
come a moment after the name; until then, and when the folder cannot be read, there is nothing in its place. Trash
rows have no icon.

**Previews** (HEM-145): a picture, a video (one frame) or an APK (its icon) fills the space of the row's icon, cut to its middle
and to the tile's radius. The type's icon shows until the preview is there, and stays when there is none; the row never
moves. TalkBack does not read a preview.

**Grid tile** (HEM-146): the preview, or the type's icon at `size.gridIcon` = 48dp in its tile color, over the name and a
file's size or a folder's count. The square is as wide as the tile, at least `size.gridTile` = 104dp, which decides the
number of columns. The name takes two lines at most and is cut in the middle, so that "(Disc 2).chd" stays to read. The
selection check and the focus ring are a row's, and so are a press, a long-press, the menu and what TalkBack reads. The
D-pad goes four ways, and a page moves by whole lines. "Grid view" in the More menu switches the open folder and
remembers it; Settings has the view of all other folders. A switch keeps the selection and what was at the top.

**Locked folders** (`Android/data`, `Android/obb`, which Android keeps private; HEM-34, designed in
HEM-73):

- *Row*: the normal folder row (folder icon, name in the row's usual colors). A stroked lock icon
  (`lock`) stands where the item count would be, at
  `size.lockIcon` = 18dp (tokens/base.json). Its line is
  1.94 wide in touch rows and 1.75 in compact (gamepad) rows. It takes the
  meta's color: `text.secondary`, and `text.tertiary` in the inactive pane. TalkBack reads "data,
  folder, private".
- *Actions*: a locked folder can be opened, to see why it is closed, and nothing else. Ⓨ, long-press,
  a tap while selecting and Ⓧ each show "Android keeps this folder private" in a snackbar instead;
  Select all leaves it out without a message. The `Android` folder itself behaves normally; what a
  copy or delete of it does with the private folders inside is left to the job queue.
- *State* (the folder opened): the empty state's layout, without the sun. The lock icon, the heading "Android keeps
  this folder private." and the line "Only the app that owns it can open it." Nothing can be put
  in it: no New button, no New folder, New file or Select all in the menu, no Paste in the clipboard
  tray (Single), and in Dual, Copy or Move to the pane showing it is refused with the same snackbar.
  Nothing in the list takes focus, so focus falls back as in the empty state (§14 Focus order: the
  pane itself in Dual, the Places button in Single). The
  hint footer shows only `Ⓐ Choose` and `Ⓑ Back` (plus the layout hint): no Menu or Mark.
- The lock icon pairs (3:1 against every surface it sits on) are in the contrast matrix. A locked
  row is never selected, but the `accent.tint` pair is kept as a guard in case that changes.

**Empty folder** (HEM-157): in the middle of the pane, the sun of the app's icon half set (96 by 54dp, `accent.orange`
over a line in `border.strong`), "This folder is empty" in `heading`, "Paste files here, or start with a folder.", and
New folder (gray, with its icon). In an archive there is only the sun and the heading. An error is in the same place, without the sun. A search
keeps its message at the top, as the keyboard comes and goes.

**Sort menu** (HEM-57): a `sort` icon button, in the app bar in Single and at the end of each pane's header
in Dual. The menu lists Name, Size, Date modified and Type (HEM-140), a divider, then Ascending and Descending; a check marks
the saved field and direction. Folders always come first. Type goes by extension, then by name. A choice closes the menu, is remembered for that
folder and shows the top of the list. A locked folder has no sort button.

**More menu** (HEM-61): a `more` icon button, last in the app bar in Single and after the sort button in each
pane's header in Dual. It lists New folder, New file, New tab, Close tab (HEM-144, with more than one), Add to bookmarks (HEM-143,
not at the root of a storage), Grid view (HEM-146) and Show hidden files (HEM-140); the prototype's other items come with their tickets. Show hidden files has a check at its end while it is on; it is off at first, and counts for every
folder and both panes. A locked folder has no More button.

**Hidden files** (HEM-140): while they are not shown, a folder that holds nothing else says "This folder has only
hidden files" and names the switch, in the empty state's layout. A new or renamed entry whose name starts with a
dot goes out of sight at once, so a snackbar says so and the list goes nowhere.

**Search** (HEM-141, no prototype artboard beyond the button): a `search` icon button, first in the app bar's actions in
Single and in each pane's header in Dual. A locked folder has none. The search takes the place of the folder's name
and path: Back and the text field in one row, then a line with how far it is ("Searching…", "12 found", "First 1,000
shown. Type more of the name.") and the "All storage" chip, which has a tint and a check while it
is on. The field has the focus at once, and results come as the user types. A result is a row of
`row.comfortable` = 56dp: its name over the path of its folder, which is cut at the start when it is long, with the
size at the end. A row's menu has Show in folder (before Copy), which goes to that row in its own folder; every other action
works as in a folder, also on results from several. Sort, More, Paste and Save here are not there during a search. Before a letter
is typed the empty state says "Type part of a name", and "Nothing found" names the chip while that is off. Back closes
the search and returns to the row the user was on; Back from a folder opened in the results returns to them. When a card
is pulled its results go, and a snackbar says so. With a gamepad, Down goes from the field over the chip to the results,
Up the same way back, and Search on the keyboard goes to the first result.

**Clipboard tray** (HEM-59, prototype `.tray`): Single only, under the list, at least `size.clipboardTray` =
56dp high, in `surface.overlay` with the sheet radius. The icon of Copy or Move, "Copy 2 items" over
"1.2 GB from ROMs" (no size when a folder is among them, no folder for search results from several), Paste here (filled) and Clear. While selecting, the
action bar takes its place. Switching to Dual hides it and keeps what is on it. Copy or Move again replaces it, and
a paste empties it. Paste reads the source folder again first: items deleted since are skipped, and the
snackbar says how many. A refusal ("A folder can't be moved into itself.") is a snackbar too, and what was
chosen stays on the tray, or selected in Dual. Pasting a copy into the items' own folder keeps both without asking.

**Files from another app** (HEM-138): the same tray, in Single and in Dual, until the files are saved. A save icon,
"2 files to save" over their size (after the name of a single file), Save here (filled) and Cancel. Save here saves into
the open folder, in Dual the active pane's. A selection's action bar takes its place in Single, and it takes the
clipboard's. Back goes up as always; at a root folder Back, like Cancel, saves nothing and returns to the other app. The
progress chip and the conflict sheet are a copy's.

**Name dialogs** (HEM-61, Rename, New folder and New file): a centered dialog in `surface.overlay`, sheet radius, up to
`size.sheetWidth` = 520dp wide. Title, the name, a line for what is wrong with it (it keeps its height
when empty, so the buttons stay in place), then Cancel and
Rename or Create (filled). The name has focus at once: a file's name is selected without its extension, a
folder's in full. A new file starts as "New file.txt". It is checked as the user types; a problem shows in `danger` with the `info` icon and turns
the filled button off. A refusal that comes after confirming ("In use by a file task") keeps the button on, so the
user can try again. D-pad Up and Down leave the text field. After it closes, the list goes to the new or
renamed row, with focus on a gamepad unless the user has moved to the other pane. A row that takes more than
5 seconds to come is not gone to.

**Trash screen** (HEM-64, no prototype artboard): Back, "Trash" and Empty Trash in the app bar, then the items
under each volume's name, last deleted first. A row is 56dp: the name over the folder it was in, the size
over the day it was deleted. An item whose origin is not known says "Unknown origin"; while it is selected,
Restore is off. There is nothing to open, so a tap (or Ⓐ) selects, and a long-press selects a range. While
selecting, the app bar is the selection header; Restore and Delete forever are in the action bar in Single
and in the app bar in Dual. Dual pinned below 600dp keeps them in the action bar, as they do not fit beside the
count. Delete forever and Empty Trash ask first. Items of a card that is out are
hidden until it is back.

**Danger dialog** (`DangerDialog`): `surface.overlay`, sheet radius. It says how many items go, their size (not
counting folders) and that it can't be undone. Cancel, then the action in `danger` with its icon, on a gray
button. With a gamepad or keyboard, focus starts on Cancel, and a button held down since before the dialog
opened presses nothing in it.

**Crash report** (HEM-151, `ReportDialog`, no prototype artboard): on the start after a crash, a dialog over any
screen. The title says that the app crashed; the text says that nothing is sent unless it is shared; the report
follows in `meta`. They scroll together. Close, then Share report (filled). With a gamepad or keyboard, focus
starts on the text, where Up and Down scroll, and past the end move to the buttons. A tap beside it does nothing.

**Delete** (HEM-60): Delete, in the action bar, the Dual header and a row's menu, sends to Trash at once. The
snackbar says "3 items moved to Trash" with Undo. Delete forever is under More (in the row's menu it is the last
item) and opens the danger dialog. Where there is no Trash, Delete opens that dialog too, and it first says why:
"This storage has no Trash.", or for results from several storages "Not all of these can go to Trash."

**Open with, Open as** (HEM-139): first in a file's row menu, and only there. A tap opens the user's default app, or
Android asks; Open with always asks. Open as is there only for a file of unknown type: a menu in the same place lists
Text, Image, Video, Audio and Any file, then Android asks which app.

**Edit text** (HEM-152): after Open as in a file's row menu, for text and for files of unknown type, and not inside an
archive. A tap on the file still opens the default app. The editor is a screen of its own: an app bar with Back, the
file's name, Find, Undo, Redo and Save, then a line with the encoding and the line endings, and at its end "Not saved" or why a file can
only be read. The text is Android's monospace face at `meta` size. Find opens a bar with the count ("2 of 4"), Previous,
Next and Close; the match has the `accent.tint` background.
- Gamepad: the D-pad moves the cursor, and Up from the first line goes to the app bar. Ⓧ goes to Save from anywhere in the
  text, Ⓐ opens the keyboard, and Ⓑ closes find, then the editor. A button that is off keeps its focus, so it is
  never lost. The footer in the text reads `Ⓐ Keyboard  Ⓑ Back  Ⓧ Buttons`.
- Keyboard: Ctrl+S saves, Ctrl+Z and Ctrl+Y undo and redo, Ctrl+F finds.
- Questions use the choice dialog (`ChoiceDialog`): the button that changes nothing is first and has the focus, and one
  that loses something is in `danger`. Leaving with unsaved text asks Keep editing, Discard or Save.

**Look inside** (HEM-134): a tap on an archive opens it in the pane like a folder, with the same rows, header and
breadcrumbs, in which the archive is one more step. An `.iso` still opens another app, as emulators need the whole file;
Look inside is first in its menu. Inside an archive nothing can be changed: Paste here, Save here, New folder, New file
and Add bookmark are not there, a row's menu has only Open in new tab, Open with, Open as, Copy and Share, and Move,
Rename and Delete are off in the action bar. Copying into it from the other pane says why not. While one
file is unpacked for another app a snackbar says so. If the archive goes away the pane goes home, with a snackbar.

**Password dialog** (HEM-135, `PasswordDialog`): the look of the name dialogs, titled "Password needed", with the name of
the archive, the password, Show password (a checkbox row, so a gamepad reaches it with Down), the line for what is wrong,
then Cancel and Unlock (filled, off while the field is empty). The text shows as dots until Show password is
ticked, and the keyboard learns nothing from it. While the password is tried the line says so; a wrong one says that it
may be wrong or that the archive is damaged, and what was typed stays. It opens by itself for a locked zip or 7z that is
tapped or extracted. After Cancel the pane says that the archive is locked, with an Enter password button that has
the focus on a gamepad. A job that needs a password has the same button in the queue sheet. A locked rar only says that it can't be opened.

**Extract** (HEM-130): between Rename and Delete in the row's menu of an archive (zip, 7z, tar, `tar.gz` and
its like, gz, bz2, xz); when one archive is selected it is
under More (Single) and in the Dual header's More. It asks nothing but a password: the files go into a folder named like the
archive, beside it, and a snackbar says so. The progress chip and the conflict sheet are a copy's.

**Compress** (HEM-136): after Extract in every row's menu, and under More for a selection. It opens the
name dialog, titled Compress, with the name of the one item, or of the open folder for several; what is typed gets
`.zip` when that is missing. The zip goes into the open folder, a snackbar says so, and the selection ends. If a
file could not be read, the queue names it.

**Details** (HEM-147): before the deletes in a row's menu, and under More for a selection. It opens a sheet: a bottom sheet
on a phone, a centered dialog of `size.sheetWidth` = 520dp on a handheld. Labels are at the start, in a column of
`size.factLabel` = 104dp, and the values beside them; from a text size of 150% on, each value is under its label (HEM-157).
One row shows its full name, the folder it is
in, type, size with the exact bytes under it, and date; a picture its size in pixels, a video also its length, an APK its name and version. A folder or a
selection shows its total size and "12 files, 3 folders", which grow while they are counted ("so far…"); a line says
when folders that Android keeps private are left out. For one file "Checksums" has Calculate at its end, then a progress bar with Stop,
then CRC32, MD5, SHA-1 and SHA-256, each with a copy button, and the "Compare with" field, which says "Match" or "No
match" in words with an icon. Close stays in view, and closing stops all of it. With a gamepad, focus starts on the
facts, where Up and Down scroll until their end is in view.

**Share** (HEM-137): between Rename and Extract in a file's row menu, after Rename in the action bar and in the Dual
header's More. Six buttons need 6 × `size.actionMinWidth`, more with large text; on a narrower phone Share is
under More. It is off while a folder is selected, and a folder's row does not have it. It opens Android's share sheet
and the selection ends. If one file cannot be handed over nothing is sent, and a snackbar says so; so
does one for more files than Android can take at once.

**Share over Wi-Fi** (HEM-149, no prototype artboard): a `wifi` row in Places, after Trash. The screen is a list like
Settings, with the same app bar and side margins. On top, whether sharing is on, why it is not, the warning that FTP is
not encrypted, and Start or Stop. Start is off without Wi-Fi or a folder, and a line says which. While it is on, the
address, the user name and the password follow in `title`, each with Copy; the password shows as dots until Show, and the
screen is left out of screenshots while it shows. Then come the shared folder, Allow changes (a switch, off at first, whose
hint says what it allows), the port and New password. While sharing is on those rows but the switch say "Stop to change"
and cannot be pressed. Last, how to connect from Windows, a Mac and Linux: a gamepad stops on each to scroll to it.
With a gamepad focus starts on Start or Stop, or on the shared folder while Start is off.

*Folder picker*: takes the list's place. The storages, then the folders in one, each a press deeper; Back goes up. Share
this folder and Cancel are above the list. Up from the first row goes to Share this folder.

**Buttons** (HEM-156): how much a button counts shows in how it is filled. None has an outline.

| Button | Look | For |
|---|---|---|
| `FilledButton` | `accent.fill` | The one main action: Paste here, Save, Unlock. At most one in a place |
| `GrayButton` | `surface.control`, text in `text.primary`, or in `danger` when it loses something for good | Another real choice: Answer, Retry, Discard, Delete forever |
| `PlainButton` | Text only, in `text.primary`; *quiet* in `text.secondary` | The way out and small actions: Cancel, Close, Copy; quiet: Clear, Not now |

Height `size.button`, row radius. The focus is the ring alone, with no layer over the fill.

**Conflict sheet** (HEM-156): "Backups already has this file" in `title` (or "a folder with this name", when a file
meets a folder), the file's name under it, then a table: a column
for what is there ("In Backups"), one for what comes in ("Copying in"), and a row each for Size and Changed. Name and
Type have a row only when they differ. Then the checkbox, and the answers as buttons of the sheet's full width, each with
what it does under its name. All of it scrolls together on a short screen; Up and Down go through every part.

**Queue sheet** (HEM-156): "File tasks". A task is its title with Pause and Cancel, its bar, and a line with how much is
done at the start, the speed in the middle and the time left at the end. The bar is `accent.fill` while it runs and
`border.strong` while it does not; TalkBack reads the percent from it. What the task needs has its button at the end of the same
line. Under "Done" a task has its size at the end, and a color only for what went wrong. Clear and Close are plain.

**Access screen** (HEM-39, HEM-156): the drawing of the app's icon in the orange and blue accents, "Let Hemisphere see your
files", why, then Allow access (filled), Pick one folder instead (gray) and, when a card can be read without it, Not now
(quiet).

**Selection and operations**: selection header · action bar · clipboard tray · progress chip ·
queue sheet · conflict sheet · snackbar with Undo · confirm dialog (danger) · confirm dialog (plain: a side effect
that can be put right, such as jobs that pause) · choice dialog (more than one way to go on)

**Snackbar** (`HemisphereSnackbarHost`): text in `surface.canvas` on `text.primary`, row radius, at least
`size.snackbar` = 48dp high, across the screen's width and above the bottom bar. It shows for 4 seconds,
longer when the user's accessibility settings ask for it. A new message replaces the one showing. With a button
(Undo, underlined, at the end) it shows for 10 seconds, so that a gamepad can reach it, and with TalkBack on until
it is used or replaced. After a rotation it shows again. On a gamepad or keyboard the lists end above it while
it shows, so it never covers the focused row. D-pad Down from the last row goes to the button and Up
goes back to the list. Its focus ring is `surface.canvas`, as the accent is not made for this surface.

**Forms and sheets**: context menu · properties sheet · rename dialog · new file/folder dialog ·
sort and view sheet · search field + scope chip · settings rows · accent picker · theme picker

**Settings** (HEM-155): four sections, Appearance, Screen and buttons, Files and About. A section's title is `title` in
`text.primary`, in line with the rows' names, and a `border.default` line across the list parts it from the section above.
Share over Wi-Fi and the licenses use the same titles. A row is a name in `body` with its value at the end in `body` and
`text.secondary`; it has a hint only when the name does not say enough. Layout modes are named by what they show:
Automatic, One pane, Two panes. The theme is a segmented choice: segments of one width in a `surface.raised` track, at most
`size.sheetWidth` wide. The chosen one has `accent.tint`, a 1dp `accent.fill` line and weight 500. When a name does not
fit in one line the segments make two columns, then one.

**Later tiers**: network connection form · cloud auth sheet · root warning · password/encryption
prompt · storage analyzer chart · app list row

**Focus states**: every interactive component has a defined gamepad focus state.

---

## 14. TalkBack

Every screen works with TalkBack and with a gamepad at the same time. The gamepad and D-pad move input
focus, and TalkBack follows it. The app never relies on TalkBack swipes to move input focus.

### Labels

| Element | TalkBack reads |
|---|---|
| File row | "Pocket Racer Turbo (USA).gba, 8.4 MB, 2 Nov 2026" (full name, never the middle-cut one) |
| Folder row | "GBA, folder, 24 items" |
| Search result | "Racer 64 (Europe).zip, Internal storage › Download › ROMs, 734 MB" |
| Selected row | the row label, then "selected" (state, not part of the name) |
| Icon button | its action: "Search this folder", "Switch to Dual", "More actions", "Leave selection" |
| Breadcrumb | "Path: Internal storage, Download, ROMs"; each crumb is a button |
| Pane | "Left pane, active" / "Right pane" |
| Tab chip | "ROMs, tab 1 of 2, selected" |
| Progress chip | "2 operations, 46 percent. Open queue", or "2 operations. Waiting for answer. Open question"; after a failure, "1 operation failed. There is not enough space. Open queue"; after a move that left originals behind, "2 originals not deleted. This storage is read-only. Open queue" |
| Accent swatch | its color name ("Teal"), as a radio button |
| File-type icon | not read (the type is in the name and the row label) |

- Icon-only buttons always have a content description. Buttons with text use the text.
- Decorative pieces (dividers, the accent bar, the status bar mock) are hidden from TalkBack.
- Danger, warning and success are read as words ("Delete", "Finished"), never as colors.

### Focus order

- Single: app bar → breadcrumbs → file list → FAB, or app bar → breadcrumbs → list → action bar while selecting.
  The clipboard tray comes after the list.
- Dual: rail → left pane (tabs → breadcrumbs → sort and More → list) → right pane. In RTL the panes swap
  sides and the order follows what is on screen.
- Sheets and dialogs trap focus until closed. On close, focus goes back to the element that opened them.
- Switching tabs puts focus on the row it was on in that tab. From the row of tabs it goes to that tab's chip. When a
  tab closes there, it goes to the tab that takes its place, or to the rows when the row of tabs goes.
- Opening a folder puts focus on its first row. Going up puts focus on the folder you came from.
- When a folder changes under the user, focus stays on its row. If that row is gone (deleted or moved), the
  row that took its place gets it, or the new last row.
- After Retry, and when a pulled card comes back, focus stays in the pane: on the row the user was on, or the
  first one. When it fails again, focus stays on Retry.
- When a folder has no rows (empty or locked), focus stays in its pane: in Dual the
  pane itself takes it, in Single it goes to the Places button. From there Down reaches New folder, which never
  takes the focus by itself. This holds when opening the folder, on L1/R1
  into its pane and on L2/R2 onto its tab, so Ⓐ never flips the layout or opens the queue by accident.

### Announcements

| Event | Announcement |
|---|---|
| Selection changes | "3 selected, 1.2 GB" |
| Copy or Move, Single | "3 items on the clipboard. Go to a folder and paste." |
| Operation starts / ends | "Copying 3 items to ROMs" / "Copied 3 items to ROMs" |
| Delete | "1 item moved to Trash", then the Undo button (the snackbar stays while TalkBack is on) |
| Layout switch | "Dual layout" / "Single layout" |
| Active pane change | "Right pane, SD card, ROMs" |

Use polite live regions. Progress is announced at start, at end and on error, not on every percent.

---

## 15. Localization and RTL

- All text comes from string resources, with plurals (`3 items`, `1 item`) and no text built by
  string concatenation.
- Layout uses start and end, never left and right, so RTL mirrors it: rail on the right, breadcrumb
  separators point left, back and "Copy → other pane" arrows flip.
- **Filenames and paths are user data**: they are bidi-isolated (`BidiFormatter` / `TextDirectionHeuristics.FIRSTSTRONG_LTR`),
  so a Latin filename reads left to right inside an RTL layout and an Arabic one reads right to left
  inside an LTR layout. Sizes and dates use the locale's number and date format.
- **Breadcrumbs** run from the root at the start edge. They scroll so the closest folder is visible,
  in both directions.
- **Middle-cut filenames** keep the end of the name (extension and region tag) and cut the middle,
  measured in grapheme clusters so emoji and combined letters are never split. In RTL the kept part
  is still the end of the name in logical order.
- **L2/R2** move to the next and previous tab in reading order, so in RTL R2 moves left. Tabs are
  a list, not sides.
- **L1/R1 hints**: L1 always goes to the pane on the physical left and R1 to the right, because
  those are physical buttons. The L1 and R1 chips stay one pair in physical order (L1 left of R1) at the
  end of the footer. In RTL that end is the left side; the rest of the footer mirrors. Pane names
  that TalkBack reads ("Left pane", "Right pane") are physical too.
- Strings can grow by 40% (German, Russian) without clipping: buttons and chips grow, rows ellipsize the
  name, never the size.
- Test with an RTL pseudo-locale (`ar-XB`) and a long-text pseudo-locale (`en-XA`).

---

## 16. Test devices

"Phone" and "handheld" in every UI check mean these profiles. Sizes are in dp.

| Profile | Window (dp) | Layout | Reference devices | Emulator profile |
|---|---|---|---|---|
| Phone | 412 × 915 portrait | Single | Pixel 8 class | Pixel 8 (API 35) |
| Small phone | 360 × 800 portrait | Single | Budget 6.5" phones | Custom: 1080 × 2400, 480 dpi |
| Handheld | 960 × 540 landscape | Dual | 1080p handhelds such as Retroid Pocket 5 and AYN Odin 2, at 320 dpi | Custom: 1920 × 1080, 320 dpi, landscape |
| Small handheld | 640 × 360 landscape | Dual | The same handhelds at 480 dpi, or 720p handhelds at 320 dpi | Custom: 1920 × 1080, 480 dpi, landscape |
| Handheld portrait | 540 × 960 | Single (below 600dp) | Handheld profile rotated | Handheld profile rotated |

The dp size of a handheld depends on its display density setting, which differs by model and
firmware: 1920 px at 320 dpi is 960dp, at 480 dpi it is 640dp. Both are 600dp or wider, so both
are Dual. Read the real value on a device with `adb shell wm size` and `adb shell wm density`, and
add the device to this table once it is measured.

- Screenshots for a UI ticket: Phone and Handheld, each in light, dark and AMOLED, with touch and
  with gamepad focus. The small profiles and handheld portrait are checked by hand when a ticket
  changes layout.
- Gamepad checks use a real pad or the emulator's D-pad and button keys. The prototype maps a
  keyboard to the pad (see its notes panel).

---

## 17. Launcher icon

Two halves of a world: a half sun on top, and two lists side by side below it, like the two panes. Cesar chose the
drawing over the first icon, a sleeping cat (HEM-24), because it fits the name and other file apps mostly use a folder
(HEM-127). HEM-129 centered it and gave it the app's colors. The prototype is version A, "Gray and blue":
https://claude.ai/artifact/8vJcUt1FvqWr2PDpRq8vnD

| Part | Token (dark theme) | Color |
|---|---|---|
| Background | `surface.overlay` | `#202226` |
| Sun | `accent.orange.fill` | `#EF8E5A` |
| Lists | `accent.blue.fill` | `#80A9FE` |

- The icon uses only the app's colors. A drawable cannot read the token files, so the values are copied into it, and
  `LauncherIconTest` fails when one no longer matches its token.
- The icon is the same in the light and dark system themes, and does not follow the accent picked in Settings. The
  themed (monochrome) icon uses the same shapes in one color, with the lists at 60% so the sun stands out.
- The drawing looks centered: its weight (the average place of its whole shape, opacity aside) is within 0.5dp of the canvas center.
  Centered outer edges are not enough, because a big shape pulls the drawing to its side.
- The drawing stays inside the 66dp safe zone of the 108dp canvas (`LauncherIconTest`).

---

## Open items

- Name: no file manager called Hemisphere on Play, F-Droid or GitHub (checked 2026-11-16).
  Bare "Hemisphere" is crowded (Hemisphere GNSS trademarks, Hemisphere Games), so the store
  name is **Hemisphere Explorer** (in-app and icon: "Hemisphere") and the package ID is `io.github.ctorres345.hemisphere`. Do a
  USPTO/EUIPO search before the first public release on any channel (ADR 0003).
