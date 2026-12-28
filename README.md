# Hemisphere

An open-source Android file manager for phones and Android gaming handhelds.
Store name: **Hemisphere Explorer**.

> Two halves, one mind: one pane on a phone, two on a handheld.

<!-- The pictures are the app's own screenshot tests, so they stay up to date with the code. -->
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="feature/browser/src/test/screenshots/Gamepad_selecting_dual_dark.png">
  <img src="feature/browser/src/test/screenshots/Gamepad_selecting_dual_light.png" width="800" alt="Dual layout on a handheld: internal storage on the left, a USB drive on the right, and the gamepad button hints at the bottom">
</picture>

*On a handheld: two folders side by side, driven with a gamepad.*

<p>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="feature/browser/src/test/screenshots/browser-file-types-phone-dark.png">
  <img src="feature/browser/src/test/screenshots/browser-file-types-phone-light.png" width="200" alt="A folder on a phone, with a colored icon for each file type">
</picture>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="feature/browser/src/test/screenshots/Selection_many_phone_dark.png">
  <img src="feature/browser/src/test/screenshots/Selection_many_phone_light.png" width="200" alt="Three files selected on a phone, with Copy, Move, Rename, Share, More and Delete at the bottom">
</picture>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="feature/trash/src/test/screenshots/Trash_list_phone_dark.png">
  <img src="feature/trash/src/test/screenshots/Trash_list_phone_light.png" width="200" alt="The Trash screen, with deleted files grouped by storage">
</picture>
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="feature/settings/src/test/screenshots/Settings_dark.png">
  <img src="feature/settings/src/test/screenshots/Settings_light.png" width="200" alt="The Settings screen: theme, accent color, layout, face buttons and how long to keep deleted files">
</picture>
</p>

*On a phone: file list, selection, Trash and Settings.*

## Status

The first release is being prepared. There is no download yet; to try the app now,
[build it yourself](#build-it-yourself). Releases will come to GitHub and F-Droid first.

Until then, work lands on the `mvp` branch. `main` gets the first release as one squash-merge.

## What it does

- **Browse** internal storage, SD cards and USB drives. Sort by name, size, date
  or type, and show or hide hidden files.
- **Search** by name in a folder and everything in it, or on all storage.
- **Bookmark folders.** Your bookmarks and common folders such as Download and Pictures are in Places, one
  step away.
- **Single and Dual layouts.** One pane on a narrow screen, two side by side on a wide one. You can
  also fix the layout yourself, separately for portrait and landscape.
- **Tabs**: keep up to 8 folders open in each pane.
- **Copy, move, rename, delete, and create folders and files.** In Dual, send files straight to the other pane.
- **A queue for long jobs**, with progress, pause and cancel. Jobs keep running in the background.
- **Safe with your files.** When a name is taken you choose Skip, Replace or Keep both. Deleted files
  go to Trash: tap Undo right after, or restore them for 30 days (you can change this in Settings). After that they
  are removed for good. Where there is no Trash, the app asks before it deletes for good.
- **Look inside archives**: zip, rar, 7z, tar, gz, bz2 and xz open like a folder. Copy out only the files you
  want, or open one in another app. Disc images (iso) too, with Look inside in their menu.
- **Extract archives** and disc images. The files go into a folder next to the archive.
  Zip and 7z files with a password ask for it. The app never saves the password.
- **Make a zip** from any files and folders you select.
- **Previews** of pictures, videos and APKs in the file list.
- **List or grid**, remembered for each folder.
- **File details**: size, place, what a folder holds, and checksums to test if a download is a good copy.
- **Open files in your default app**, or pick another with Open with. APKs open in Android's installer.
- **Edit text files**, such as notes and settings of emulators, with undo and find. Up to 1 MB.
- **Share** one or many files, and save files that other apps share with Hemisphere.
- **Share a folder with your computer over Wi-Fi** (FTP), to put files on the device or take them off it with no cable.
  The computer can only read until you allow changes.
- **Light, Dark and AMOLED themes**, with 8 accent colors.
- **Private.** No ads and no tracking: Hemisphere sends no data anywhere by itself. After a crash it offers a
  report that you can read, and only you can share. Android lists the internet permission for the app, which
  sharing a folder with your computer over Wi-Fi needs. That is off until you start it.

## Gamepad controls

Every screen works with a D-pad. While you use a gamepad, a ring shows which item has the focus.

| Button | In the file browser |
| --- | --- |
| D-pad or left stick | Move the focus |
| A | Open |
| B | Clear the selection, or go back |
| X | Menu |
| Y | Mark a file. Hold it and move to mark several |
| L1 / R1 | Switch pane (Dual) |
| L2 / R2 | Previous or next tab |
| Right stick | Page up or down |
| Start | Open the job queue |
| Select | Switch between Single and Dual |

These are the Xbox positions. On a Nintendo-style pad A swaps with B, and X with Y. The app detects some
of these pads by itself; for the others, set it in **Settings → Face buttons**.

## What you need

- Android 8.0 (API 26) or newer.
- Access to your files. Android asks for it on first launch. You can also pick a single folder instead;
  a folder picked this way has no Trash.
- Some SD cards and USB drives need one more permission. The app asks for it. On Android 8 to 10 this is
  needed before it can change files on any of them.

## Build it yourself

You need the Android SDK with API 37, and a Java install to start Gradle. Gradle downloads JDK 17 if
it is missing.

```sh
git clone https://github.com/ctorres345/Hemisphere.git
cd Hemisphere
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

`./gradlew check` runs the tests and code checks. [`CONTRIBUTING.md`](CONTRIBUTING.md#checks) has the rest of
what CI looks at.

## How it is built

Kotlin and Jetpack Compose, split into modules with three layers (screens, use cases, data).

| Read this | For |
| --- | --- |
| [`docs/architecture.md`](docs/architecture.md) | The modules and how they fit together |
| [`docs/adr/`](docs/adr/) | The big decisions and their reasons |
| [`docs/design-system.md`](docs/design-system.md) | Layouts, input, colors, type and spacing |
| [`docs/code-guidelines.md`](docs/code-guidelines.md) | The code rules |
| [`GLOSSARY.md`](GLOSSARY.md) | What the project's words mean |

## Contributing

Read [`CONTRIBUTING.md`](CONTRIBUTING.md) first. Every commit needs a DCO sign-off
(`git commit -s`). Please follow the [Code of Conduct](CODE_OF_CONDUCT.md).

Found a security problem? Report it privately, as described in [`SECURITY.md`](SECURITY.md).

## License

Each file is covered by one of these licenses:

| What | License | File |
| --- | --- | --- |
| The app: source code, build files, resources and everything not listed below | GNU GPL v3.0 or later | [`LICENSE`](LICENSE) |
| Documentation: `docs/` and the top-level `.md` files (except the Code of Conduct), plus the design token files in `tokens/` | MIT | [`LICENSE-MIT`](LICENSE-MIT) |
| [`CODE_OF_CONDUCT.md`](CODE_OF_CONDUCT.md), adapted from the Contributor Covenant 2.1 | CC BY 4.0 | [creativecommons.org](https://creativecommons.org/licenses/by/4.0/) |

When a file is not listed in the last two rows, the GPLv3 applies. The MIT files can be reused in
other projects, including closed-source ones; the app cannot.

Copyright (C) 2026 Cesar Torres. The app is free software under the GNU GPL, version 3 or (at
your option) any later version, with no warranty. See [`LICENSE`](LICENSE).
