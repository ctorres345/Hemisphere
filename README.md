<p align="center">
  <img src="assets/brand/logo.svg" width="128" alt="Hemisphere icon: a half sun above two lists, side by side like the app's two panes">
</p>

<h1 align="center">Hemisphere</h1>

<p align="center">
  <strong>Two halves, one mind.</strong><br>
  An open-source Android file manager: one pane on a phone, two on a gaming handheld.
</p>

<p align="center">
  <a href="https://github.com/ctorres345/Hemisphere/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/ctorres345/Hemisphere/android.yml?branch=mvp&label=build" alt="CI status"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white" alt="Android 8.0 or newer">
  <img src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin and Jetpack Compose">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-GPL--3.0--or--later-80A9FE" alt="License: GPL 3.0 or later"></a>
  <a href="#private-by-design"><img src="https://img.shields.io/badge/ads%20%26%20tracking-none-EF8E5A" alt="No ads and no tracking"></a>
  <a href="https://ko-fi.com/pandaveloper"><img src="https://img.shields.io/badge/Ko--fi-support%20the%20project-FF5E5B?logo=ko-fi&logoColor=white" alt="Support the project on Ko-fi"></a>
</p>

<p align="center">
  <a href="#what-it-does">What it does</a> ·
  <a href="#screenshots">Screenshots</a> ·
  <a href="#gamepad-controls">Gamepad controls</a> ·
  <a href="#install">Install</a> ·
  <a href="#how-it-is-built">How it is built</a> ·
  <a href="#contributing">Contributing</a> ·
  <a href="#support-the-project">Support</a> ·
  <a href="#license">License</a>
</p>

<!-- The pictures are the app's own screenshot tests, so they stay up to date with the code. -->
<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="feature/browser/src/test/screenshots/Grid_handheld_gamepad_dark.png">
    <img src="feature/browser/src/test/screenshots/Grid_handheld_gamepad_light.png" width="860" alt="Dual layout on a handheld: internal storage as a grid with picture previews on the left, a USB drive on the right, and the gamepad button hints at the bottom">
  </picture>
</p>

> **Status:** the first release is being prepared. [v0.3.0](https://github.com/ctorres345/Hemisphere/releases/tag/v0.3.0)
> marks what is built so far, but there is no APK to download yet. To try the app now,
> [build it yourself](#build-it-yourself). Releases will come to GitHub and F-Droid first, as **Hemisphere Explorer**.

## What it does

| 📂&nbsp;Find&nbsp;your&nbsp;files | |
|:---|:---|
| **Browse** | Internal storage, SD cards and USB drives. Sort by name, size, date or type, and show or hide hidden files. |
| **Single and Dual** | One pane (Single) on a narrow screen, two side by side (Dual) on a wide one. |
| **Tabs** | Keep up to 8 folders open in each pane. |
| **Search** | By name, in a folder and everything in it, or on all storage. |
| **Bookmarks** | Your bookmarks and common folders such as Download and Pictures are in Places, one step away. |
| **List or grid** | Remembered for each folder, with previews of pictures, videos and APKs. |

| 🚚&nbsp;Move&nbsp;them&nbsp;safely | |
|:---|:---|
| **Everyday work** | Copy, move, rename, delete, and create folders and files. With two panes, send files straight to the other one. |
| **A queue for long jobs** | Progress, pause and cancel. Jobs keep running in the background. |
| **No surprises** | When a name is taken you choose Skip, Replace or Keep both. |
| **Trash** | Tap Undo right after a delete, or restore files for 30 days (you can change this in Settings). After that they are removed for good. Where there is no Trash, the app asks before it deletes for good. |

| 📦&nbsp;Open&nbsp;what&nbsp;is&nbsp;inside | |
|:---|:---|
| **Look inside archives** | zip, rar, 7z, tar, gz, bz2 and xz open like a folder. Copy out only the files you want, or open one in another app. Disc images (iso) too, with Look inside in their menu. |
| **Extract** | Archives and disc images, into a folder next to the archive. Zip and 7z files with a password ask for it. The app never saves the password. |
| **Make a zip** | From any files and folders you select. |
| **Edit text files** | Such as notes and settings of emulators, with undo and find. Up to 1 MB. |
| **File details** | Size, place, what a folder holds, and checksums to test if a download is a good copy. |

| 📡&nbsp;Share&nbsp;and&nbsp;open | |
|:---|:---|
| **With your computer** | Share a folder over Wi-Fi (FTP), to put files on the device or take them off it with no cable. The computer can only read until you allow changes. |
| **With other apps** | Share one or many files, and save files that other apps share with Hemisphere. |
| **Open with** | Open files in your default app, or pick another. APKs open in Android's installer. |

| 🎨&nbsp;Make&nbsp;it&nbsp;yours | |
|:---|:---|
| **Themes** | Light, Dark and AMOLED, with 8 accent colors. |
| **Layout** | Fix Single or Dual yourself, separately for portrait and landscape. |
| **Face buttons** | Xbox or Nintendo positions, see [Gamepad controls](#gamepad-controls). |

### Private by design

No ads and no tracking: Hemisphere sends no data anywhere by itself. After a crash it offers a report that you
can read, and only you can share. Android lists the internet permission for the app, which sharing a folder with
your computer over Wi-Fi needs. That is off until you start it.

## Screenshots

<table>
  <tr>
    <td align="center">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="feature/browser/src/test/screenshots/browser-file-types-phone-dark.png">
        <img src="feature/browser/src/test/screenshots/browser-file-types-phone-light.png" width="200" alt="A folder on a phone, with a colored icon for each file type">
      </picture>
      <br><sub>An icon for each file type</sub>
    </td>
    <td align="center">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="feature/browser/src/test/screenshots/Selection_many_phone_dark.png">
        <img src="feature/browser/src/test/screenshots/Selection_many_phone_light.png" width="200" alt="Three files selected on a phone, with Copy, Move, Rename, Share, More and Delete at the bottom">
      </picture>
      <br><sub>Select many files</sub>
    </td>
    <td align="center">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="feature/jobs/src/test/screenshots/QueueSheet_states_phone_dark.png">
        <img src="feature/jobs/src/test/screenshots/QueueSheet_states_phone_light.png" width="200" alt="The File tasks sheet on a phone: jobs copying, paused and waiting for an answer, each with its progress">
      </picture>
      <br><sub>A queue for long jobs</sub>
    </td>
    <td align="center">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="feature/trash/src/test/screenshots/Trash_list_phone_dark.png">
        <img src="feature/trash/src/test/screenshots/Trash_list_phone_light.png" width="200" alt="The Trash screen, with deleted files grouped by storage">
      </picture>
      <br><sub>Trash</sub>
    </td>
  </tr>
</table>

<table>
  <tr>
    <td align="center">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="feature/browser/src/test/screenshots/LookInside_handheld_gamepad_dark.png">
        <img src="feature/browser/src/test/screenshots/LookInside_handheld_gamepad_light.png" width="410" alt="On a handheld, the left pane looks inside a zip file while the right pane shows the folder it is in">
      </picture>
      <br><sub>Look inside a zip</sub>
    </td>
    <td align="center">
      <picture>
        <source media="(prefers-color-scheme: dark)" srcset="feature/editor/src/test/screenshots/Editor_find_handheld_dark.png">
        <img src="feature/editor/src/test/screenshots/Editor_find_handheld_light.png" width="410" alt="The text editor on a handheld, finding a word in an emulator settings file">
      </picture>
      <br><sub>Edit an emulator&#39;s settings</sub>
    </td>
  </tr>
</table>

## Gamepad controls

Made for handhelds: every screen works with a D-pad. While you use a gamepad, a ring shows which item has the focus.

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

## Install

There is no APK yet, so for now you build the app yourself.

### What you need

- Android 8.0 (API 26) or newer.
- Access to your files. Android asks for it on first launch. You can also pick a single folder instead;
  a folder picked this way has no Trash.
- Some SD cards and USB drives need one more permission. The app asks for it. On Android 8 to 10 this is
  needed before it can change files on any of them.

### Build it yourself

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

Read [`CONTRIBUTING.md`](CONTRIBUTING.md) first. Work lands on the `mvp` branch; `main` gets the first release as one
squash-merge. Every commit needs a DCO sign-off
(`git commit -s`). Please follow the [Code of Conduct](CODE_OF_CONDUCT.md).

Found a security problem? Report it privately, as described in [`SECURITY.md`](SECURITY.md).

## Support the project

Hemisphere is free. If it helps you, you can [buy me a coffee on Ko-fi](https://ko-fi.com/pandaveloper).

<a href="https://ko-fi.com/pandaveloper"><img src="https://ko-fi.com/img/githubbutton_sm.svg" alt="Support me on Ko-fi" height="36"></a>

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
