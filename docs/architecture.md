# Hemisphere architecture

Status: **accepted** (HEM-2, approved by Cesar on 2026-11-17).

This is how the app is built. Read it before every feature ticket.
The visual rules live in [`design-system.md`](design-system.md); the code rules that follow from
this file live in [`code-guidelines.md`](code-guidelines.md). Decisions that are hard to undo have
an ADR in [`adr/`](adr/). Domain words are in [`../GLOSSARY.md`](../GLOSSARY.md).

## 1. MVP scope

The MVP is what lands on `main` as the one squash-merge from `mvp`. The rest of v1 follows in
normal releases. See ADR [0001](adr/0001-mvp-scope.md).

| In the MVP | Out (rest of v1) |
| --- | --- |
| Browse internal storage, SD card and USB OTG, up to 8 tabs per pane | Moving a tab to the other pane |
| Single and Dual layouts, Auto mode, per-orientation pin | Gallery view |
| List and grid view, sort by name, size, date, type; hidden files on or off | |
| Places drawer (phone) and rail (Dual) | |
| Breadcrumbs, search by name | Creating 7z and tar archives |
| Selection (touch and gamepad) | Image viewer |
| Copy, move, rename, new folder, new file, details with checksums | Permissions and owners |
| Copy or move to the other pane (Dual), clipboard tray (Single) | Button remapping |
| Job queue with progress, pause, cancel, notification | Material You accent |
| Conflict sheet (Skip, Replace, Keep both, apply to all) | Drag and drop between panes |
| Look inside zip, 7z, rar, tar, iso and gz, bz2 and xz files, or extract them into a folder beside them; pack files into a zip | |
| Share files, open them in another app, save files that other apps send | |
| Edit text files in a simple editor | Colored code, replace, choosing an encoding |
| Delete to Trash, Undo, restore, empty Trash | Comfortable density |
| Full gamepad support with the default mapping and Face buttons setting | |
| Light, Dark, AMOLED and the 8 accents | |

Network shares (v1.x) and cloud, root and plugins (v2) are out of v1 entirely.

## 2. Modules

Three layers, as in Google's guide to app architecture: UI, domain and data. Each arrow means
"depends on". Arrows only point down.

```
                          ┌──────────┐
                          │   app    │  Activity, DI root, nav host, services
                          └────┬─────┘
        ┌──────────────┬───────┴───────┬────────────────┬──────────────┐
        ▼              ▼               ▼                ▼              ▼
 feature:browser  feature:jobs  feature:settings  feature:trash  feature:crash     UI layer
                               │                              feature:editor
        └──────────────┴───────┬───────┴────────────────┴──────────────┘           (screens, ViewModels;
                               │                                                    feature:ftp not drawn)
                               │  (features also use core:designsystem, core:input, core:mvi,
                               ▼   core:platform; simplified, the table below is authoritative)
                         ┌───────────┐
                         │core:domain│                              Domain layer
                         └─────┬─────┘                              (use cases)
               ┌───────────────┼───────────────┐   (implementation, hidden from features)
               │               │               │   core:ftp, not drawn: uses the three below
               ▼               ▼               ▼
           core:jobs ───► core:data ───► core:fs                    Data layer
               ├───────► core:archive ─────► core:fs
               └───────────────────────────► core:fs
                                               │
             every module above ──api──► core:model                 Shared value types
```

| Module | Owns | Depends on |
| --- | --- | --- |
| `app` | `MainActivity`, Hilt root, top-level Navigation 3 host, the job service and the FTP service, the crash handler, manifest permissions | every module |
| `core:model` | Plain Kotlin value types shared by every layer: `VolumeId`, `FsPath`, `EntryKey`, `Entry`, `Listing`, `FsResult`, `FsError`, `Capabilities`, job states | nothing (a pure Kotlin/JVM module) |
| `core:designsystem` | Tokens generated from `tokens/*.json`, `HemisphereTheme`, shared components, the focus ring, `InputMode` and `LocalInputMode`, button-hint glyphs | nothing in the app |
| `core:input` | Last-input tracking (touch or gamepad), the gamepad map, Face buttons setting, key and axis handling, `OnGamepadAction` for screens. It sets the value of `LocalInputMode`. | `core:designsystem`, `core:data` |
| `core:platform` | Small Android-side interfaces a screen needs directly: `ShareUriProvider` and `FilePreviews` (section 3) | `core:model` |
| `core:mvi` | The shared strict-MVI base (section 6.1): `MviViewModel` and the `Reducer` type. No Compose. | nothing in the app |
| `core:domain` | Use cases (section 6.2) and the domain models that combine data from several sources, such as a folder listing with its saved sort | `core:model` (`api`); `core:fs`, `core:jobs`, `core:data`, `core:ftp` (`implementation`) |
| `core:fs` | The file-system abstraction (section 3), volumes, the local and SAF providers, MediaStore scans; implements `ShareUriProvider` and `FilePreviews` | `core:model`, `core:platform`; `core:fs-testing` (tests only) |
| `core:jobs` | The job queue (section 4), conflicts, Trash (section 5), and the `state.db` Room database that stores them | `core:fs`, `core:data`, `core:archive` |
| `core:archive` | Reading archive files (section 3): the formats, and the checks that keep a hostile archive from writing outside its folder or filling the storage | `core:model` (`api`), `core:fs`; `core:fs-testing` (tests only) |
| `core:data` | The `user.db` Room database, DataStore settings, their repositories, the `VolumeStore` implementation, the crash report, reading and saving text files and the drafts of their unsaved text (section 3, "Text files"), the license list the build puts in the APK, the FTP server's settings and password | `core:fs`; `core:fs-testing` (tests only) |
| `core:ftp` | The FTP server (section 4a): when it is on, what of the shared folder a client sees and may change, and Apache FtpServer behind it | `core:model` (`api`), `core:fs`, `core:jobs`, `core:data`; `core:fs-testing` (tests only) |
| `core:fs-testing` | `InMemoryProvider`, `FakeVolumeRepository` and the abstract `FileSystemProviderContract` suite every provider must pass; used by test source sets only | `core:model`, `core:fs` |
| `core:testing` | Test fakes for every data-layer interface (`FakeJobQueue`, fake repositories) and `core:fs-testing` re-exported, used by test source sets only | `core:fs-testing`, `core:fs`, `core:jobs`, `core:data`, `core:ftp` |
| `feature:browser` | The Browser screen: shell (Single and Dual), panes, file list, selection, clipboard tray | `core:domain`, `core:designsystem`, `core:input`, `core:platform`, `core:mvi` |
| `feature:jobs` | Progress chip, queue sheet, conflict sheet. `app` shows them above every screen (Browser, Trash, Settings), so a conflict can be answered from anywhere. | `core:domain`, `core:designsystem`, `core:input`, `core:mvi` |
| `feature:settings` | Settings screens (theme, accent, layout pin, Face buttons, Trash retention) and the Licenses screen | `core:domain`, `core:designsystem`, `core:input`, `core:mvi` |
| `feature:crash` | The report of the last crash, which `app` shows over every screen on the next start (ADR [0008](adr/0008-privacy.md)) | `core:domain`, `core:designsystem`, `core:mvi` |
| `feature:editor` | The text editor: read, edit, undo, redo, find and save one text file | `core:domain`, `core:designsystem`, `core:input`, `core:mvi` |
| `feature:ftp` | "Share over Wi-Fi": starts and stops the FTP server, shows what to type on the computer, and picks the shared folder | `core:domain`, `core:designsystem`, `core:input`, `core:mvi` |
| `feature:trash` | The Trash screen: list, restore, empty | `core:domain`, `core:designsystem`, `core:input`, `core:mvi` |

Rules:

- Packages follow modules: `io.github.ctorres345.hemisphere.core.fs`,
  `io.github.ctorres345.hemisphere.feature.browser`, and so on.
- A `feature:*` module never depends on another `feature:*` module. Features talk through
  `app` (navigation keys) or through a `core:*` module.
- `core:*` modules never depend on `feature:*`.
- A `feature:*` module depends only on `core:domain`, `core:designsystem`, `core:input`, `core:mvi` and (for
  sharing) `core:platform`, never on `core:fs`, `core:jobs`, `core:data` or `core:ftp`. `core:domain` takes
  the data modules as `implementation` and exposes only `core:model` as `api`, so providers, the
  `JobQueue` and repositories are not reached through `core:domain`. A build file could still
  declare one directly, so `./gradlew check` runs a module-graph check task: it lists the allowed
  dependencies per module type and fails the build on any other edge, including Compose in
  `core:domain`, `core:fs`, `core:jobs`, `core:data`, `core:ftp` or `core:archive`. It also fails when an edge these rules
  require is missing: `core:model` as `api` from the data layer, `core:platform` and
  `core:domain`; the data layer as `implementation` from `core:domain`; and the data layer as
  `api` from `core:testing`, which also exposes `core:fs-testing` as `api`. The table lists what a module may use, so an edge it lists that a
  module does not use yet is not required.
- The convention plugins give every module's tests JUnit and `kotlinx-coroutines-test`, and every
  Android module's tests `core:testing` (`testImplementation`), so build files do not list them.
  `core:testing` and the modules it is built from (`core:model`, `core:fs`, `core:fs-testing`,
  `core:jobs`, `core:data`, `core:ftp`, `core:archive`, `core:platform`) do not get `core:testing`; the module-graph check fails
  if one does. `core:testing` declares `core:fs`, `core:fs-testing`, `core:jobs`, `core:data` and `core:ftp` as `api`, so test
  code (and only test code) gets the fakes and the data interfaces needed to build real use cases over them.
- `core:fs-testing` lets the data layer test against `InMemoryProvider` without `core:testing`:
  `core:fs`, `core:jobs`, `core:data`, `core:ftp` and `core:archive` may declare it as `testImplementation` (and only that). It
  depends on `core:model` and `core:fs` and nothing else, so it never loops with them: `core:fs`'s
  tests use it on top of `core:fs`'s main code, where `LocalProvider` (internal) runs the contract
  suite.
- `core:domain`, `core:fs`, `core:jobs`, `core:data`, `core:ftp`, `core:archive` and `core:mvi` have no Compose dependency. They are
  tested on the JVM. `core:domain` is an Android library module (its dependencies are), but its
  own code imports nothing from `android.*`.
- `core:input` is UI infrastructure, not a screen: it may read the Face buttons setting from
  `core:data` directly.
- New features (such as a viewer) arrive as new `feature:*` modules.
- `core:archive` reads archive formats (see ADR [0004](adr/0004-archive-libraries.md)) and knows nothing of
  jobs: `core:jobs` depends on it, because extracting is a job. A new format is added inside
  `core:archive` only; its [README](../core/archive/README.md) says how.

## 3. `core:fs`: the file-system abstraction

The rest of the app never sees `java.io.File`, a raw path string, or a `content://` URI. It sees
`FsPath` and a `FileSystemProvider`. The one exception is `ShareUriProvider.shareableUri`, which hands a URI
straight to an `Intent` for another app (open with, share) and is never parsed or stored. In the other direction the files that another app sends are
URIs until they are saved: the app carries them as text (`ReceivedFile`), and only `ReceivedFiles` looks into them. This is what lets SMB, SFTP and cloud plug in later without a
rewrite. See ADR [0006](adr/0006-file-system-abstraction.md).

```kotlin
// Sketch, not final code. The value types live in core:model, the interfaces in core:fs.
@JvmInline value class VolumeId(val value: String)    // stable identity, see "Identity" below
@JvmInline value class ProviderRef(val value: String) // opaque: SAF document ID, later a cloud file ID

class FsPath(                     // not a data class: equality is by key, not by every field
    val volume: VolumeId,
    val segments: List<String>,   // names, for display, breadcrumbs and conflict checks
    val ref: ProviderRef? = null, // a lookup hint; see "Identity"
) {
    val key: EntryKey             // what equals() and hashCode() use
}

// One child of a folder. It does not repeat the full path: the caller knows the parent.
data class Entry(val name: String, val ref: ProviderRef?, val kind: Kind, val size: Long?, val modified: Instant?)

// One emission of a listing: everything read so far, sorted by `sort`, plus whether reading is done.
data class Listing(val entries: List<Entry>, val complete: Boolean, val error: FsError?, val sort: FolderSort?)

interface FileSystemProvider {
    val capabilities: Capabilities  // idAddressed, move, randomAccess, resume, replace, serverCopy, setTimes, watch, ...
    fun list(dir: FsPath): Flow<FsResult<List<Entry>>>             // raw batches; the flow ends when the folder is done
    suspend fun childNames(dir: FsPath): FsResult<List<String>>   // names only, to count a folder's items; reads through list() by default
    suspend fun stat(path: FsPath): FsResult<Entry>
    suspend fun openRead(path: FsPath, offset: Long = 0): FsResult<Source>  // offset > 0 only if capabilities.resume
    suspend fun openRandomAccess(path: FsPath): FsResult<SeekableSource>    // only if capabilities.randomAccess; use RandomAccessOpener
    suspend fun openWrite(path: FsPath, mode: WriteMode, sizeHint: Long? = null): FsResult<Sink> // WriteMode.Append only if capabilities.resume
    suspend fun createDirectory(path: FsPath): FsResult<Entry>
    suspend fun rename(path: FsPath, newName: String): FsResult<Entry>
    suspend fun move(from: FsPath, to: FsPath): FsResult<Entry>     // same volume, only if capabilities.move
    suspend fun copy(from: FsPath, to: FsPath): FsResult<Entry>     // same volume, server side, only if capabilities.serverCopy
    suspend fun replace(from: FsPath, to: FsPath): FsResult<Entry>  // takes the place of `to` in one step, same folder, only if capabilities.replace
    suspend fun setTimes(path: FsPath, modified: Instant): FsResult<Unit> // only if capabilities.setTimes
    suspend fun freeSpace(volume: VolumeId): FsResult<Long?>        // null when the backend cannot tell
    suspend fun delete(path: FsPath): FsResult<Unit>                // permanent
    suspend fun deleteEmptyFolder(path: FsPath): FsResult<Boolean>  // never what is inside; false = kept
    fun observe(dir: FsPath): Flow<Unit>                            // change signal, may be a no-op
}

// In core:platform, kept out of FileSystemProvider so that interface stays plain Kotlin.
interface ShareUriProvider {
    suspend fun shareableUri(path: FsPath): FsResult<Uri>  // FileProvider or SAF URI, for Intents only
}

// In core:fs: private room on internal storage, for work that must seek or that keeps bytes for later.
interface ScratchSpace {
    fun free(): Long
    fun create(): SeekableByteChannel   // java.nio.channels: read, write and seek; gone once closed
}
```

- **Volume identity**: `VolumeId` is stable across mounts and reboots, because resuming a job
  and restoring from Trash depend on it. Internal storage is `primary`; an SD card or USB drive
  is its file-system UUID (`StorageVolume.getUuid()`); a folder granted by hand is its tree URI;
  a network share (v1.x) is its saved connection id. A removable volume with no UUID gets a
  random id saved in `VolumeStore`, matched by capacity (not the label or kind, which come from a
  description the system translates when the volume has no label), and the user confirms the
  match before a job resumes on it. FAT serials are 32 bits and can repeat across cards, so a
  resumed job also checks that its next source and target still look as recorded (size and
  modified time) and pauses with `VolumeUnavailable` if not.
- **Overlapping volumes**: a folder granted by hand that lies inside a volume the app already
  has and can read (a folder on an SD card read by path on Android 8 to 10) does not become a
  second volume. It extends that volume's write access to the granted subtree, which still has no
  Trash. A folder inside another readable folder granted by hand adds nothing, and a folder (or
  a card's root) that holds folders granted by hand replaces them; a revoked folder picked again is
  saved anew. A grant outside every volume the app can read becomes its
  own volume, so a folder picked in internal storage while all-files access is denied, or on a card
  that still needs a grant, can be browsed. One set of files never has two `VolumeId`s, so the
  per-volume job lock holds. Only Android's storage provider has document ids that show where a
  folder lies (`<uuid>:<path>`); for any other document provider only the same tree counts as
  inside (`placeGrant` in `core:fs`).
- **Entry identity**: an `EntryKey` is `(volume, ref)` on a provider with the `idAddressed`
  capability (cloud drives, v2), where two entries in one folder can share a name. On every
  other provider it is `(volume, segments)`, with each segment case-folded on a
  case-insensitive volume. `FsPath` equality, selection, scroll anchors, conflict checks and
  database lookups all use the key, never the string form.
- **`ref` is a hint** on name-addressed providers (local, SAF): the provider must be able to
  find the entry from `segments` alone, and falls back to them when the `ref` gives `NotFound`.
  A volume's provider can change between mounts (permission revoked, Android 10 to 11 upgrade),
  and SAF document ids on external storage change when a parent is renamed, so a saved `ref` may
  be stale. Only `idAddressed` providers rely on it.
- **Listing**: `ObserveFolderUseCase` turns the provider's batches into `Listing` emissions: all
  entries read so far, sorted on `@DefaultDispatcher`, with `complete = false` until the last
  batch. A 10,000-entry folder paints its first rows before the rest are read. Rows keep their
  key, so gamepad focus stays on the same entry while later batches land. An error part-way
  through keeps the entries read so far, sets `error`, and the screen shows them with a Retry
  banner. Change signals from `observe` are debounced (300 ms) before a relist, so a copy into
  the open folder does not relist on every file; a folder that never goes quiet still relists every
  2 s. A job that touched the folder (its destination, or the folder that holds one of its roots)
  relists it at once when it finishes, after any read already running (a cancelled job after the
  300 ms, as it cleans up after its status), and a provider
  without `watch` (SAF) relists only then and when the screen resumes. A relist is sent once,
  complete, so rows keep their keys and focus does not jump. The Browser stops watching 5 s after its
  screen hides, and reads each shown folder once when it shows again. When the folder's volume goes away the
  listing is empty with `VolumeUnavailable`, also for a folder granted by hand on a card that is out, and when the
  volume is back the folder is read again by itself: for a few seconds a `NotFound` is not believed, as Android
  reports a card before its storage provider can read it. Budget: in a 10,000-entry folder the first
  rows show in under 300 ms on a low-end handheld (section 10).

- **Received files** (HEM-138): the share sheet of another app opens `MainActivity` with the URIs of its files. That is
  untrusted input, so `ReceivedFiles` reads `content:` URIs of other apps only. A `file:` URI would be opened with this
  app's own storage access, and this app's own provider would give out what it lends to others. A provider that throws is
  an error (`NotLent` when it does not let the file be read), never a crash. The files wait in the Browser's state
  (`received`) behind the access gate, until the user picks a folder or cancels, which closes the Activity and so shows
  the other app again. An intent that Recents repeats is ignored: its files can no longer be read.
- **Opening a file in another app**: `shareableUri` gives a SAF document's own URI, and a `FileProvider`
  URI for a file read by path. On Android 8 to 10 a file on a removable volume goes by its document,
  or by path when there is no grant or SAF sees another file there. The `FileProvider` shares internal
  storage and `/storage` only (`share_paths.xml` in `core:fs`), never the app's private folders, so the
  app's own `home` folder is refused. The `Intent` grants read access only. The Browser keeps the tapped
  file in its state (`opening`) until the screen has started the other app, and drops it if the pane leaves
  the folder first. A tap starts `ACTION_VIEW` as it is, so Android opens the user's default app for the type, or asks
  when there is none; the app keeps no list of defaults. Open with always shows Android's chooser. A file whose
  type Android does not know goes as `*/*`, and a tap on it shows the chooser too: a default for `*/*` would take
  every such file. Open as sends one as the type the user picks. An APK goes to Android's installer the same way. That needs
  `REQUEST_INSTALL_PACKAGES`: without it the installer closes without a message. The installer asks the
  user before it installs anything. The first APK leads the user to Android's "Install unknown
  apps" switch. Android 11 closes the app when that switch changes, also from never asked to off, which
  happens as soon as the installer opens for the first time (seen on emulators; Android 12 and 13 do not); a job
  running then ends as any job does on process death (§4), so most come back as `Paused`.
  So on Android 11, while a job is active and the switch is off, the Browser warns before it opens an APK.

- **Sharing files with other apps**: Share uses the same URIs, all of them in the `Intent`'s clip data so that
  each one is granted, for reading only. The files wait in the Browser's state (`sharing`) as a tapped file does.
  Android fails an app whose `Intent` is too big (1 MB for everything in flight), so the Browser measures it first
  and refuses above a quarter of that. More than 1,000 files are refused without looking them up.
- **What is inside a file** (HEM-147): `FileFactsReader` in `core:fs` reads a picture's or a video's size, a video's length,
  and an APK's name and version with the same readers, for the details sheet. A broken file has none.
- **Previews** (HEM-145): `FilePreviews` in `core:platform`, implemented in `core:fs` with Android's own readers, so
  no image library ships. A photo is decoded at the size of the preview (`ImageDecoder`, or `BitmapFactory` before
  Android 10), a video gives the frame in its middle, and an `.apk` its icon. Android reads a package by path only, so an
  APK on a card read through SAF keeps its type's icon. So does a file that cannot be read, a JPEG or HEIF over 128 megapixels,
  another picture over 32, as its format can need memory for every pixel, and one more than 32 times longer than wide. A row asks once it has been
  on screen for 100 ms and stops when it leaves; two files are read at a time. Previews are kept in
  memory (an eighth of the app's, at most 48 MB) and in the cache folder (`previews`, at most 64 MB, the ones unused
  for the longest time go first), by the file's `EntryKey`, size and date, so a changed file gets a new one. The names of those
  files say nothing, and Android never backs up the cache folder.
- **`Volume`**: one storage root (internal, an SD card, a USB OTG drive; later an SMB share).
  `VolumeRepository` lists volumes and emits when one is mounted or removed. At start it lists internal
  storage at once and the cards once each has answered the read and write probe, which takes seconds on a
  card still busy with the writes of a stopped copy. So code that takes a missing card for a removed one (a
  pane going home, a job pausing) waits: `awaitVolume` for one volume, `observeSettledVolumes` for the list.
- **`VolumeStore`**: an interface in `core:fs` for what must be saved about volumes (SAF grants,
  ids of volumes without a UUID, later network connections and their credentials).
  `core:data` implements it, so `core:fs` does not depend on `core:data`, and network providers
  (v1.x, one module each, such as `core:fs-smb`) add no cycle.
- **Providers in the MVP**:
  - `LocalProvider`: direct file access where the storage permission allows it and the volume
    has a readable path. See ADR [0002](adr/0002-storage-permission.md).
  - `SafProvider`: `DocumentsContract`, for volumes without a usable path and for any tree the
    user grants by hand.
  - `LegacyRemovableProvider` (Android 8 to 10 only): reads an SD card or USB drive by path,
    which the legacy permission allows and which lists several times faster than SAF, and
    writes through its SAF volume-root grant, which the legacy permission cannot. On AOSP the SAF
    document id of a file on such a volume is `<uuid>:<relative path>`, so its `SafProvider`
    tries that id first. It is not a documented contract: if the id is missing or names another
    file, the provider looks the document up by name from the root. Before changing an entry that
    exists, the path view and SAF must agree on it (name, kind, file size); if they do not, the
    change fails with `Io` and nothing is written. Its capabilities are SAF's (move only), and it
    does not watch folders. Without a root grant the volume is `ReadOnly`: browsable, every change
    `ReadOnly`, and the app asks for the root as it does for a volume that needs a grant.
  - **One provider object owns each volume**. `VolumeRepository` picks it when the volume mounts:

    | Volume | Android 8 to 10 | Android 11+ |
    | --- | --- | --- |
    | Internal storage | Local | Local |
    | SD card | `LegacyRemovableProvider` with a volume-root grant; read-only (no grant) until the user grants its root; SAF if its path is not readable | Local if its path is readable, else SAF, volume-root grant |
    | USB OTG drive | Same as SD card | Local if its path is readable, else SAF, volume-root grant |
    | A folder the user granted by hand | SAF | SAF |

    **Volume-root grant**: when a removable volume mounts without a saved grant, the app asks
    for access to its root (`StorageVolume.createAccessIntent` on Android 8 and 9,
    `createOpenDocumentTreeIntent` on 10+), checks that the returned tree is that volume's root,
    and saves the grant. A volume-root grant is a whole volume and can have Trash. On Android 11+
    the system blocks root grants for internal storage and `Download/`, and may block the root of
    an SD card the device maker marks as reliable; on most devices such a card has a readable
    path anyway. If the root grant is refused, or the user picks a subfolder, that folder is
    treated as a folder granted by hand (no Trash; see "Overlapping volumes" when the volume is
    already readable by path). The app asks once per mount and app run, only while storage access
    is granted, so backing out of the picker does not bring it back until the card is mounted again
    or its grant is revoked. The tree is that volume's root when it comes from Android's storage
    provider and its document id is `<uuid>:`; a volume without a UUID cannot be confirmed, so its
    pick is a folder granted by hand, and such a card on Android 8 to 10 stays read-only.

    **`SafProvider`** is name-addressed: a saved document id is never trusted, since a document
    moved to another folder can keep its id and a renamed folder changes the ids under it on
    Android's storage provider. There the id built from the path is tried first; otherwise the
    folders are walked by name. A case-only rename on a case-folding volume goes through a temporary
    name, since the provider counts the entry's own name as taken. After every create, rename and move it reads the
    display name back; a provider that saved another name (`" (1)"`, an added extension, a FAT
    character swapped) has the step undone and the call returns `AlreadyExists`. Files are created
    as `application/octet-stream`, so no extension is added. Capabilities: `move` on Android's storage provider, none elsewhere (other providers may not move). SAF volumes
    take the FAT name rules (the storage provider swaps the characters FAT refuses) and fold case.
    A `SecurityException` (grant revoked) is `AccessDenied`, and the volume list then checks its
    grants again: the volume turns `NeedsGrant`. Without all-files access, the app leaves the access
    screen as section 7 says, and the folder the user picked, else a card, is the home folder.

    **Readable** means the app can list the volume root by path. On Android 11+ that normally needs
    all-files access, but some devices (AYN Odin 2 Portal, Android 13) let every app read and write the
    SD card root without it. **Writable** means it can also
    create and delete a probe file there. On Android 11+, Local needs both; a readable but not
    writable path gets SAF. On Android 8 to 10, `LegacyRemovableProvider` needs only a readable
    path, because its writes go through SAF. A folder granted by hand is its own volume, rooted
    at the granted folder, and never has Trash (we do not create trash folders
    inside a folder the user picked).
- **MediaStore** is not a provider. After a write, `core:fs` asks MediaStore to rescan the
  changed paths so other apps see them. It knows nothing of hidden folders or most cards, so previews do not come from it.
- **Errors** are values: `FsResult` is `Ok` or `Err(FsError)`. `FsError` is a sealed type
  (`NotFound`, `AccessDenied`, `NoSpace`, `AlreadyExists`, `ReadOnly`, `Unsupported`, `VolumeUnavailable`,
  `FileTooLarge`, `InvalidName`, `AuthRequired`, `Offline`, `Timeout`, `Io(cause)`). The MVP
  providers never return the three network errors, but the UI handles them from the start. No exception crosses the `core:fs` boundary
  except `CancellationException`, which is always rethrown so Pause and Cancel work. The UI
  turns each `FsError` into a message and, where it can, an action (Retry, Grant access); raw
  exception text never reaches the screen.
- **Volume limits**: each `Volume` reports its file-system limits (maximum file size, forbidden
  name characters, case-insensitive names). FAT32 SD cards and USB drives cap files at 4 GB and
  reject `: ? " * | < > \` in names. `core:fs` reads the file-system type from the mount table (on Android
  11+ the `/mnt/media_rw/<uuid>` mount behind the FUSE view): `vfat` gets the FAT32 preset; exFAT
  (and Samsung's `sdfat`, which serves both) gets the FAT name rules and no size cap; anything
  unknown gets no preset, and the write's own `FileTooLarge` (`EFBIG`) is the backstop. `JobRunner` checks each item against the destination's
  limits before copying that item's bytes, and conflict checks use `EntryKey`, so they ignore
  case on case-insensitive volumes.
- **Serialized paths**: `FsPath` has one stable string form, defined in `core:model`. It starts
  with a version tag and carries the `ProviderRef` when there is one. The parser reads every
  older version. The string form is for storage only: Room tables store it next to a separate
  key column (the serialized `EntryKey`) and look rows up by the key, so a new string version or
  a refreshed `ref` never hides an old row. No other code builds or parses either form.
- **Random access** (reading archives, the image viewer) uses `openRandomAccess`. `SeekableSource`
  is a read-only `SeekableByteChannel`, which Commons Compress accepts. Callers go through
  `RandomAccessOpener` in `core:fs`: where the provider answers `Unsupported` (also for one file, such as a SAF
  document behind a pipe) it copies the file into a scratch file first. The copy can be stopped, and one that does not
  fit is `InternalStorageFull`, as the user may be looking at a card with plenty of room. Closing the
  `SeekableSource` removes the copy. Callers never see `File`.
- **Scratch files** live in a `scratch/` folder under `noBackupFilesDir`, not the cache folder, because Android may
  purge the cache while the job runs. Each loses its name as soon as it is open, so the system frees it when it is
  closed or the app dies, and nothing is left to clean up. They never appear as a volume. Only data-layer modules
  (`core:fs`, `core:archive`) use `ScratchSpace`.
- **Files packed as one** (a solid 7z, a packed tar): the walk asks for files by name, and such an archive can only
  be unpacked from the start of a run. `RunReader` in `core:archive` goes through a run once and keeps in a scratch file
  what it comes by that the walk will still ask for. It leaves as much of internal storage free as the whole archive
  unpacks to, since the files may be going there. Without room it unpacks the run again: slower, but right. When that
  would come to several times the archive, it stops and says that internal storage is too full.
- **Rar** has two halves in `core:archive`. `RarList` reads what the archive holds, in Kotlin. libarchive, which is
  native code, only unpacks: `RarInput` writes it a new, plain rar around the packed bytes of the files it is asked
  for. So a crafted name, link or date never reaches native code, and neither does a set of parts, which libarchive
  reads wrong when a part ends inside the start of a packed block. `src/main/cpp/README.md` there says how libarchive
  is built and updated.
- **Looking inside an archive** (HEM-134): what an archive holds is a volume of its own, whose id says where the archive
  is (`FsPath.insideArchive`, `VolumeId.archive`). So a path in it is a plain `FsPath`, and listing, sorting, search,
  history, breadcrumbs, saved state and the copy job work inside one without knowing it. `ArchiveVolumes` in
  `core:archive` wraps the real `VolumeRepository` and answers for such ids with `BrowsedArchive`, a read-only
  provider; `observeVolumes` never lists one. Whoever asks which card the bytes are on uses `FsPath.storage`.
  The archive is open only while it is read, as Android ends an app that holds a file open on a card that is pulled.
  Its checked list is kept until the file's size or date changes. When the file is gone the listing is `NotFound`, and
  the pane goes home. A packed tar has no list, so opening one reads it whole. An archive in an archive is a plain file.
- **Passwords** (HEM-135): a zip or 7z with a locked file is `PasswordNeeded` as a whole until `VolumeRepository.unlock`
  took the right password for it. `ArchivePasswords` then remembers it, by the archive's path, and `ArchiveOpener` uses it
  for whatever reads that archive: a pane, a job, or a file handed to another app. It is in memory only: never in
  `state.db`, in saved state or in a log (`ArchivePassword.toString` does not tell it). So after the app was closed it
  is asked for again. The formats let some wrong passwords pass, so the start of a locked file, in a zip the
  smallest one, is read and its checksum compared. Bytes that are not packed only show it at their end, so `unlock` then
  reads all of the smallest such file. A locked archive that is damaged looks the same as a wrong password, and the message says both.
  When another archive takes the place of the one that was unlocked, its password is forgotten. A locked rar is
  `PasswordNotSupported`.
- **A file in an archive for another app** is unpacked into `opened/` in the cache folder first (`OpenedCopies` in
  `core:fs`), and the other app gets a link to that copy. All copies are deleted at the next app start.
- **Disc images** (`IsoFormat`) are read in Kotlin: ISO 9660 with the names of Rock Ridge, else Joliet, else its own.
- **Seekable writes** (planned, not built yet: 7z creation, rest of v1): `SevenZOutputFile` needs a
  `SeekableByteChannel`, which a `Sink` cannot give. The writer creates a scratch file, writes
  the archive to it, then copies it to the destination through
  `openWrite`, with the usual temp name, conflicts and progress. Both stages are one job, and
  the job owns the scratch file: it closes it when it ends, fails or is cancelled. A scratch
  file cannot be resumed, so after process death that job becomes `Failed` (not `Paused`) and says
  so. Limit: the archive is built on internal storage, so creating a 7z for an SD card needs that much free
  internal space too.
- **Capabilities** decide behavior, not the provider type. Example: a move inside one volume
  uses `move` only when the provider has it. Trash is not a provider capability: `core:jobs`
  decides per volume whether it has Trash (section 5).
- **Hidden app entries**: `.Trash-hemisphere`, `.hemisphere-part-*` and `.hemisphere-rename-*` are the app's own files.
  `core:jobs` owns the rule that names them (`InternalEntries`). `ObserveFolderUseCase` drops
  them from listings, and the job walker skips them, so a whole-volume copy does not copy the
  Trash.
- **Hidden files** are the user's entries whose name starts with a dot. `ObserveFolderUseCase` and
  `ObserveFolderCountsUseCase` leave them out unless the setting shows them, and the listing says how many
  it left out. Turning it on or off reads no folder again. Jobs never look at the setting: a folder is
  copied, moved or deleted with all it holds.
- **Search**: `SearchFilesUseCase` walks the folders level by level, so the near ones come first, and sends what it
  found so far. There is no index on disk. It skips what cannot be read, the app's own files, private folders and links,
  and stops at 1,000 results. The flow goes on after the walk: a folder that a finished job changed is read again, and a
  volume that comes or goes brings or takes its results. Changes by other apps show only when the search runs again.
- **Threading**: providers are `suspend` and run their blocking work on an injected
  `IoDispatcher`.
- **Test double**: `InMemoryProvider` in `core:fs-testing` (re-exported by `core:testing`). Every
  `core:jobs` and use-case test runs on it. It can act as name-addressed or `idAddressed`, can be
  case-insensitive, can fail or stall any call on demand, and reports free space, so both identity
  rules and the error paths are tested. `FileSystemProviderContract`, in the same module, is the
  suite every provider subclasses (`InMemoryProvider` today; the local and SAF providers once their
  tests have a module that may use `core:fs-testing`, see §2); it pins that `rename`, `move`, `copy`
  and `openWrite(Create)` onto a taken name return `AlreadyExists` and change nothing. The fake keeps
  names unique in a folder even when `idAddressed` (only a seeded listing may repeat a name), so
  one contract covers both identity rules; a cloud provider's own tests cover two files with one
  name. Faults also cover streams (`failNextStream`: a read, write or close that throws).
- **Streams**: `Source` and `Sink` are `java.io.InputStream` and `OutputStream`. `Sink.close()`
  returns only after the bytes are synced to storage, so a job may rename its temp file to the final
  name right after it.

### Text files

The text editor (HEM-152) reads a whole file and saves it whole, through `TextFileRepository` in `core:data`. It does not
use the job queue: a save is short, and the user waits for its answer.

- **Sizes**: up to 1 MB can be edited, up to 10 MB can be read, and more is refused. A text with a line of more than
  20,000 characters can only be read, in parts, because Android lays out a line at a time.
- **Encoding** (`TextCodec`): a byte order mark decides, then valid UTF-8, then UTF-16 without a mark when enough of it
  is plain letters, else ISO-8859-1. Bytes that are no text are refused. The encoding, the mark and each line's ending are
  kept, so a file saved with no change has the same bytes. A character the encoding cannot hold stops the save, and the
  user can save as UTF-8.
- **Saving** (`ProviderTextFiles`): the new text goes to a temporary file (`.hemisphere-part-*`) in the same folder, is
  synced, checked, and takes the original's place with `replace` in one step. A provider without `replace` (SAF) first renames the
  original out of the way, then renames the new file, then deletes the original. The save is written to a private journal
  first (`text-saves`), so one cut short by a crash or a pulled card is settled when the volume is there again
  (`TextSaveRecovery`): the file is under its name, whole, old or new. The original is deleted only when the file has the
  SHA-256 that the journal says; else it stays beside it as a copy.
- **Changed meanwhile**: the SHA-256 of what was opened is compared with what is there right before the save.
  When they differ nothing is written, and the user picks: replace, save a copy, or cancel.
- **Jobs**: `core:data` asks `FileClaims`, which `core:jobs` implements. A file that an unfinished job uses, or that is in a
  folder one uses, is not saved over. While a save runs, a job that needs the file is refused as it is
  for one that another job uses.
- **Unsaved text** is kept as a draft in a private file (`text-drafts`) a second after a change (five for a long text) and
  when the app leaves the screen, never in saved state,
  which is too small for it. It is deleted after a save or a discard, and only the newest 20 are kept.
- **The view** is Android's `EditText`, inside Compose: Compose's own text field lays out all of the text on each key,
  which takes seconds with 1 MB.

Known limit: Android 11+ blocks `Android/data` and `Android/obb` for every app, even with
all-files access, at a real storage root: internal storage, an SD card or a USB drive (also when a
SAF volume-root grant serves it). The browser shows these folders as locked, with a short
explanation. The rule goes by the volume's kind, not the path text: a folder granted by hand
(`GrantedFolder`) that holds its own `Android/data` lists it normally.

## 4. `core:jobs`: the job queue

Copy, move, delete, restore, rename, new folder and new file run in a queue that we own. Long jobs run in
a foreground service. See ADR [0005](adr/0005-job-queue.md).

```
use case ──enqueue(Job)──► JobQueue ──persists──► Room (jobs, cursor, records)
                          │
                          ├── starts ──► JobService (type dataSync, notification)
                          │                    │
                          │                    └── runs ──► JobRunner ──► FileSystemProvider
                          │
ObserveJobsUseCase ◄── StateFlow<List<JobState>> (progress chip, queue sheet, notification)
```

- **Job**: one user action (copy 3 items to `/SD/ROMs`). **Item**: one file inside a job.
- **What is stored**: the job's roots (sources, destination, options) and a cursor: the relative
  path of the last finished item in a depth-first walk sorted by a fixed ordinal comparator (code
  points, not the locale), plus `bytesDone` of the current file. Resume walks again and skips
  everything at or before the cursor, so files that were moved away or added elsewhere do not
  shift it. A copy writes the path as the root's index in the request, then the path from the
  root's parent (`0/Games/a.rom`); a folder counts as finished once it is created, so its
  contents come after it. Next to the temp file the job stores the walk path of the file it
  belongs to and that source's size and modified time when its copy started, so a resume
  continues only that file and only if its source did not change. There is no row per item written up front: a 100,000-file folder starts copying at
  once. Progress lives in memory and is written to Room at most once a second and when a file
  finishes.
- **Records** that must outlive the job (failures, skips, what Undo needs) grow by one row per
  file they cover. They are written in the same Room transaction that advances the cursor, so a
  crash never leaves finished files without their records and Undo is never silently partial.
  Undo covers delete, move, rename, new folder and new file (section 5), and of a copy only what it replaced, so a copy
  writes records only for failures, skips and each Replace, with an Undo step for the new file (no detail). A `Skip` row has the source that was left out. A `Replace` row has
  the removed target and, as its detail, its Trash id (none: deleted for good). It is written before
  the new file takes the name, so a `Failure` after it means the new file never did.
- **Counting**: a counting pass runs beside the copy and fills in the totals for the progress
  bar. It does not hold back the first byte, and a count still going when the copy is over is
  dropped. A resumed job counts only what is left and adds what earlier runs finished. Entries the
  destination refuses count as items without bytes.
- **States**: `Queued → Running → (Paused | WaitingForConflict) → Done | Failed | Cancelled`.
- **Volume removed** (SD card or USB drive pulled): every unfinished job that touches it moves to
  `Paused` with a `VolumeUnavailable` error, and resumes only if the same volume comes back. The queue
  watches the volume list for this. Reads and writes on a pulled card fail before the system reports
  it, so a runner also looks at the volume before it records a failure, and pauses instead (an I/O
  error on a removable volume waits up to 500 ms for that report); the saved cursor then stays as
  after a kill. A job runs without a check only while the app saw its volumes stay mounted since it
  was queued, or since a run replaced the temp file or finished the item it stopped in. Android may
  kill the app that has a file open on a pulled card, so after a restart every job is checked. The
  check looks at the removable side of that item: the destination folder is there and the source has
  its recorded size and modified time. If not, the job is `Paused` again. When only the temp file (or
  the file it became) is missing, which a pull can cause, or when the job is a permanent delete (also from Trash), which
  records nothing to compare, the user is asked to confirm the card, as below. Trash, restore, rename, and a
  copy or move that stopped between items also record nothing; they destroy nothing, so they go on by
  the volume id alone, and a cloned card with the same id is not noticed. A temp file on a
  destination that may have been out is not continued, as its last bytes may never have reached the
  card: that file starts over. A pane showing the volume falls back to internal storage.
- **Volume matched by capacity** (no UUID, `Volume.matchedByCapacity`): a job on it that was paused
  because the volume went away, or that comes from an earlier run of the app, is `Paused` with
  `needsVolumeConfirmation` when it is resumed, until the user confirms the card
  (`resume(id, sameVolume = true)`). An unfinished case-only rename never asks.
- **One long job runs at a time per destination volume**; jobs on different volumes may run in
  parallel (at most 2).
- **Short jobs**: rename, new folder and new file are jobs too, so they share the queue's records, Undo
  and errors. They run at once, in the app process, without starting the service and without
  waiting behind a long job. Two jobs may not overlap: `JobQueue.enqueue` checks this
  atomically, in both directions (a short job against queued and running long jobs, and a long
  job against unfinished short jobs). Paths overlap when one is the other, or an ancestor or
  descendant of it, so renaming `/SD` while copying into `/SD/ROMs` is refused too. A job claims
  its roots and each entry it creates in the destination (`destination/<root name>`); those claims
  are exclusive. The destination folder itself is a shared claim: two copies may write into one
  folder, but no job may change that folder or an ancestor while another writes into it. The
  refused job is not queued; the user sees "In use by a file task". A rename waiting on the conflict sheet
  keeps its claim until it is answered or cancelled.
- **Rename**: the use case checks the new name against the volume's limits before enqueueing.
  The conflict check skips the entry being renamed: on a case-insensitive volume `a.txt` to
  `A.txt` has the same `EntryKey`, so it is a case-only rename, not a conflict. A case-only
  rename goes through a temp name (`.hemisphere-rename-<job>`), because some file systems ignore
  a rename to a name that differs only in case. It does so on every volume,
  since limits may not say that a volume folds case (Android's internal storage), unless the folder
  lists the new name as another entry; that is a conflict, or an `AlreadyExists` failure where the
  limits fold case. The job never asks the volume for the new name before the
  rename: Android can remember that answer and then fail the rename (HEM-110). The job
  records each step, and stores the path the provider returned after the first step (SAF may return
  a new document id), as for temp files; the second step renames that path and then checks the final
  name in the folder's listing. If the app dies
  between the steps, the rename finishes when the job's volume is next mounted. This is the one
  exception to "Nothing resumes silently" below, because until then the user's file is hidden.
  Rename temps are never deleted by temp-file cleanup. The first step saves the temp path it
  asks for before it runs, and once it is done the second step runs even if the job is being
  paused, so only a kill can land between them; a failed second step puts the old name back. So does a
  first step that reached the disk although the provider reported an error (HEM-115).
  On mount, under the volume's job lock, the scan looks at every rename job that saved a temp
  path: one that is not finished is resumed and finishes from its cursor. A finished one whose
  temp is still there gets its new name if it failed, or its old name if it was cancelled (a
  failed one falls back to its old name); when those names are taken it cannot finish, so the temp
  is renamed to `Recovered <job>`, with a ` (n)` suffix while that name is taken. The record is
  kept while the volume cannot tell where the temp is, and "Clear finished" keeps such a job
  until the scan settles it. A failed rename tries its old name, then `Recovered <job>`, at once. A `.hemisphere-rename-*` entry with no job record at all (the app data was
  cleared, or the card comes from another device) is not found yet: that needs a walk of the whole
  volume, so the file stays hidden.
  A name taken by another entry shows the conflict sheet with Skip and Keep both, never Replace. The
  job asks without holding the volume's job lock.
- **New folder** and **New file**: the job's one root is the new entry, so a copy into its parent never blocks
  it. A taken name is shown as an error in the name dialog, before the job is
  queued; `AlreadyExists` from the provider is the backstop. Undo deletes the entry only if it
  is still empty (section 5).
- **Names**: the use cases check a new name against the volume's limits and refuse the app's own
  names (`.Trash-hemisphere`, `.hemisphere-part-*`, `.hemisphere-rename-*`) with `InvalidName`;
  the runners check again as a backstop. Each short job writes one Undo step: the renamed entry's
  new path with its old name, or the new entry.
- **Fast paths**: a move inside one volume uses `move` when the provider has the `move`
  capability. Copy plus delete is used only across volumes or when `move` is missing. A copy
  inside one volume uses `copy` when the provider has `serverCopy` (network shares, v1.x). A folder
  moved onto a folder of the same name merges: its entries move one by one, each in one `move`.
- **Space check**: when the counting pass ends, the job compares the bytes still to copy with
  `freeSpace` and pauses with `NoSpace` if they cannot fit. Before each file it checks that file
  alone. A `NoSpace` error from a write is the backstop. `null` (unknown) skips the checks. A pause
  for space records no failure and keeps the temp file, except after a failed write, whose bytes
  cannot be trusted. A runner pauses its own job by throwing `JobPausedException`; a cancel asked
  for meanwhile wins. The check of the whole job leaves out what needs no lasting room: files whose
  name is taken at the destination (the user may skip them; each file is still checked alone before it is
  written), and roots a move copies inside the
  destination's own volume (no `move` capability), since each of their files is deleted before the
  next one is copied.
- **Move across volumes** deletes each source file right after its copy is complete and renamed
  into place, not at the end, so a stopped move never leaves two full copies to clean up. A move
  walks like a copy (same cursor, same temp files), and saves each file's place right before its
  rename into place, marked as rename-due (`cursor_rename_due`), so a resume or a cancel takes a
  file under the final name for its own only after that marked save; a root on the destination's volume with the
  `move` capability is one `move` call instead, with its position saved as the current item first,
  so a run that dies after the call knows on resume that the root it finds gone is in the
  destination. For each other file, after the rename into place a fresh `stat` of the copy and the
  source must show two files of one size; then the file's Undo step is saved with the cursor and a
  mark that its source is due (the cursor's current item is the cursor itself, with the source's
  size and time), the source is deleted, and the mark is cleared. A resumed run that finds the mark
  deletes the source then, only if it still has that size and time; else both are kept. A
  cancel waits for these steps (and for a whole-root `move` and its Undo step): a cancelled job is
  never resumed, so a cancel there would leave the file in both places or without a record. A run
  that died mid-item and is then cancelled is settled by the move's cancel cleanup
  (`JobRunner.cancelled`, whose records the queue saves) from the saved cursor: a due source is
  deleted once the copy checks out and the source is unchanged, else kept and recorded; a file
  renamed into place (rename-due) with no Undo step saved is deleted from the destination, as the
  source still holds it; a root moved whole with no Undo step saved is moved back. When a volume
  is missing at that moment, the item is recorded as possibly in both places. `NotFound` counts as
  gone only when the folder can be listed without the entry (a pulled card answers `NotFound` too). Before a source is deleted the copy's folder is synced (`FileSystemProvider.syncFolder`, an `fsync` of the folder on Local, best effort): Android writes names on an SD card at once but on internal storage seconds later, so without it a power cut could leave the source removed and the copy still under its temp name (HEM-96). A check that fails keeps the source and
  records a failure; a copy of the wrong size is this job's own and is deleted. A source that cannot be deleted (a
  read-only card) is recorded as "copied, source kept" (`SourceKept`); the copy stays and the job
  still ends Done. Source folders are removed after the walk, deepest first, each with
  `deleteEmptyFolder` and only when its copy exists; a folder that still holds entries (a file that
  failed or arrived during the move) stays and is recorded as kept. `deleteEmptyFolder` is atomic on
  Local (`rmdir`); SAF has no such call (`deleteDocument` is recursive), so on SAF the emptied
  source folders are kept and recorded.
- **Move records**: each moved file, and each root moved whole, gets an Undo step with its new path
  and, as its detail, its old path (`FsPath.encode`). A removed source folder gets a
  `SourceFolderRemoved` row (the folder, and the folder its files went to, which may have existed
  before: folders merge), so Undo recreates it and never moves a merged folder back. A
  `SourceKept` row after an Undo step for the same source means that file was only copied. A folder the
  move made in the destination gets a `FolderMade` row, saved with the cursor, so Undo removes only those.
  An Undo step also keeps the entry's kind, size and modified time as the job left it.
- **Copy** streams in chunks through `openRead`/`openWrite`, writes to a temp name, then renames.
  A failed or cancelled item leaves no half-written file under the final name.
- **Extract** (HEM-130) is a copy whose source is an archive: `ExtractJobRunner` gives the copy a read-only
  provider over the archive's checked list, so progress, pause, conflicts, the space check and Undo of
  replaced files are the copy's own. The files go into a folder named like the archive, beside it; if that
  folder exists they merge into it. `core:archive` makes the list safe first. A path that leaves the folder, a link,
  or a name the app keeps for itself is left out and shown as a failure of that file. An archive that claims
  more data than it can hold, or has too many entries, is refused whole (`Unsafe`), and so is one that takes more memory
  to unpack than the app may use (`TooMuchMemory`). A locked one is not queued before its password is known; when the app
  was closed meanwhile, the job pauses until it is given (`JobNeed.Password`), and so does a copy out of one. A packed tar and
  a single packed file have no list, so they are unpacked once before the first file is written, which shows as
  "Counting files". While a file is read, it may not give more bytes than its list says and its checksum must match.
  Any part of a rar in parts will do: when it is `Damaged` by itself, the job finds the others in the same folder by
  their names (`ArchiveType.partsOf`) and reads them as one file. Without one of them the archive is `Damaged`.
- **Compress** (HEM-136) is a copy of one file, the new zip, which is made while it is copied: `CompressJobRunner` gives
  the copy a read-only provider with that one file, and reading it reads the roots (`newZip` in `core:archive`). So
  the temp file, a full storage, a pulled card, the conflict for a name taken meanwhile and Undo of a replaced file are
  the copy's, and nothing is built on internal storage first. Progress counts what goes in. The zip has a file's time
  and an empty folder, and leaves out the app's own files (`InternalEntries`) and so the zip's own temp file.
  Half a backup helps nobody: a file or folder that cannot be read ends the job without a zip, and
  `JobState.currentItem` then names it. When a file changes size while it is read, the zip starts over, once. What was packed cannot be found again after a pause, so a
  paused zip starts over. A zip too large for the volume (4 GB on FAT32) fails with `FileTooLarge`.
- **Receive** (HEM-138) is a copy whose source is another app: `ReceiveJobRunner` gives the copy a read-only provider over
  the received files. Their URIs and sizes are in the job's `options`, and each root is the file's new name in a folder that
  does not exist, so that a root never clashes with a job on real files. The name another app gives is untrusted:
  `SaveReceivedFilesUseCase` keeps only its last part, changes what the volume refuses and the app's own names, and numbers
  the files of one job that would share a name. A size that is known must match. A paused file starts over. Android takes
  read access back when the receiving Activity closes, so `JobService` is started with a grant of its own
  (`ReceivedAccess`). It lasts until that service stops, so a job that was paused can only go on while the Activity
  is still open, and fails with `NotLent` after that. A stop closes the stream, since the other app may keep a read waiting
  for ever. A job holds at most 1 MB of names and URIs, because a larger row could not be read back.
- **Temp files** are named `.hemisphere-part-<job>-<n>`, where `n` is a counter stored on the job
  that only goes up, and created as `application/octet-stream` so SAF keeps the name. The job stores the
  current temp file's path as the provider returns it (not the one requested), in its own field
  next to the cursor. They are deleted on cancel (also of a paused job, through the runner's
  `discard`), when a resume restarts the item, when a job fails, and when the volume mounts, for
  any finished job (`LeftoverTemps`). Only paths saved in `state.db` are deleted, never one an
  unfinished job names; a `.hemisphere-part-*` file no row names may belong to another device and is
  left alone. "Clear finished" keeps a job until its temp file is deleted.
- **Replace** (conflict choice) moves the existing target to Trash first, then renames the temp
  file into place, so Replace can be undone like a delete. On a volume without Trash the target is deleted permanently, and the conflict sheet says so with `danger`.
  The target goes only once the temp file passed its check, and only if it still has the kind, size and
  time the user saw; else the job asks again. If Trash was there when the user answered and is gone
  since, the item fails and the target stays. The cursor claims the removal before it starts
  (`cursor_replacing`: the Trash id, or `permanent`) and `cursor_replaced` marks it done, so a crash
  between the two steps is settled and recorded by the next run or by the cancel, not hidden.
- **Folder conflicts**: copying or moving a folder onto an existing folder merges them. Each file
  inside that already exists is its own conflict. Replace never applies to a whole folder: a file onto a
  folder, or a folder onto a file, offers only Skip and Keep both. An entry copied into its own folder is
  not asked about: it is kept beside itself, as Keep both would, unless no numbered name is allowed (HEM-59).
- **Pause** stops at the next chunk boundary, flushes the sink and saves `bytesDone`.
  **Resume** continues the current file when both providers have the `resume` capability and
  the source's size and modified time have not changed. It continues from the temp file's
  length when that length is at least `bytesDone` and at most the source size; the bytes
  written after the last save are a straight copy of an unchanged source, so they are valid.
  The sink is flushed before every save of `bytesDone`, so after process death the temp file is
  never shorter than the saved value. Otherwise it restarts that file. A paused or killed 30 GB
  copy does not start over.
- **Verify**: before the rename into place the temp file's length must equal the bytes written
  and the source's size, and the source's size and modified time must be what they were when the
  file started. Otherwise the file restarts once, then is recorded as a failure. A copy ends
  `Done` with its failures recorded, or `Failed` when its first run could copy nothing.
- **Modified times**: after a copy, the target gets the source's modified time when the
  destination has `setTimes`; a time that cannot be set is not a failure.
- **Conflicts** pause the job in `WaitingForConflict`. The conflict sheet answers it, from the
  progress chip, the queue sheet or the notification; "apply to all" is stored on the job. The job
  looks at the name (by `EntryKey`) before it copies any bytes; a name taken only later, which the
  provider answers with `AlreadyExists`, is asked about then and the finished temp file is kept. The
  question is a `conflicts` row with the size, time and kind of both entries, written with the status
  in one transaction. The answer stays there until the item is finished, and a folder's kept name as long
  as the job, so a resumed walk finds it. A waiting job keeps its place as its volume's one long job; jobs
  on other volumes and short jobs go on. "Apply to all" answers later conflicts it fits: Replace is not
  carried to a conflict that does not offer it, nor to a permanent delete unless it was given for one.
  The question also has the name Keep both gives. It is not saved, as a job asks again after a pause; if the
  name is taken before the entry is written, the next free one is used.
- **Keep both** has one naming rule (`KeepBothNames`): ` (n)`, from 2 up to the first free name, before
  the last dot (`a (2).txt`, `archive.tar (2).gz`), or at the end of a folder's name, a name without a dot
  and a dot file's (`Folder (2)`, `.bashrc (2)`). A name too long for the volume gets a shorter stem.
  The place of a file with a kept name is saved right before its rename, so a crash leaves no second copy.
- **Process death**: on start, jobs that were `Running` or `WaitingForConflict` become `Paused` and show in
  the progress chip with a Resume action; one that was waiting asks the same question again. Nothing resumes silently, except an unfinished case-only rename
  (see Rename), and a 7z creation job fails instead (section 3).
- **Progress on screen**: `ObserveJobsUseCase` samples the queue to 4 updates a second and adds each running
  job's speed (over its last 5 seconds) and time left. `QueueHost` (`feature:jobs`) wraps the nav host in
  `app`, so the chip and the queue sheet belong to no screen. A job that ends within one sample is only seen
  finished, so a quick rename does not make the chip flash.
- **Failures on screen** (HEM-94): a job that failed, or ended `Done` with `Failure` records
  (`JobState.itemsFailed`), keeps the chip up, saying how many failed and why, until the user closes the
  queue sheet that listed them. That is saved with the job (`failure_seen` in `state.db`), so a failure
  in the background is still said after the app was closed, and only once. A move that ended `Done` with
  `SourceKept` files (`JobState.originalsKept`) does the same (HEM-100). A kept folder is not counted: on SAF
  every emptied source folder is kept.
- **The job service**: the queue does not know about it. `JobServiceHost` (`app`) watches the queue
  and starts `JobService` when a long job is queued or running. The service stops itself when no
  long job is queued, running or waiting for an answer. A waiting job alone never starts it: after
  the process died it has no runner. It also holds a wake lock while a job works, because a foreground
  service alone does not keep the CPU awake with the screen off. When Android refuses the service
  (a start from the background), the long jobs are paused and a notification says why.
- **Notifications**: on Android 13+ the app asks for `POST_NOTIFICATIONS` when the first long job is
  queued, and not again after a denial. If it is denied, the job still runs. The progress chip and the queue sheet offer every
  action the notification has (pause, cancel, answer a conflict, resume), so nothing depends on
  the notification.
- **Android 14+** needs the `dataSync` service type and its permission (and a Play Console
  declaration, ADR [0003](adr/0003-distribution.md)).
- **Android 15+** caps `dataSync` at 6 hours a day. The service overrides `onTimeout`: it posts a
  notification, has the long jobs paused and calls `stopSelf()` at once, without waiting for them (a
  late stop crashes the app). `ForegroundServiceStartNotAllowedException` is caught at every start,
  and the jobs go back to `Paused` until the user resumes them with the app in the foreground.
- **By hand**: debug builds have `DebugJobReceiver`, which queues a copy from adb (the command is in
  its KDoc). Release builds do not contain it.

## 4a. `core:ftp`: the FTP server

Shares one folder with a computer on the same network. Why it is there, its limits and its safety rules are in
ADR [0010](adr/0010-ftp-server.md).

- **`FtpServer`** is what the rest of the app sees: `start()`, `stop()` and a `StateFlow` of `FtpServerState` (`Off` with a
  reason, `Starting`, `On` with the address and who is connected). `DeviceFtpServer` runs each start in one coroutine, which
  ends when the user stops it, the network changes or nobody is logged in for 15 minutes; all ports and files are
  closed before the state is `Off`.
- **`files`** knows no FTP. `SharedFolder` finds and lists what a client may see, through the volume's
  `FileSystemProvider`. `FolderChanges` makes its changes, each one inside `JobQueue.withClaim`. `Uploads` writes a file under
  a temp name (`.hemisphere-part-ftp-…`) and gives it its name when it is complete. The names in use are saved first
  (`UploadJournal` in `core:data`), so a `MountTask` tidies up after a killed app.
- **`engine`** knows Apache FtpServer and nothing else does. FtpServer runs a client's commands one after the other on
  threads that wait, so `SessionWatch` looks at what comes in before they do, for an `ABOR` or a client that is gone.
  `DataPorts` and `SocketData` replace FtpServer's data connection, whose text mode changes the bytes of a file.
  `SocketListener` replaces its listener, which never stops once Android has destroyed its socket (Wi-Fi gone, seen on
  Android 10).
- **Claims.** `JobQueue.withClaim(paths) { … }` holds paths for work that is no job. `enqueue` answers `InUse` for a job that
  overlaps one, and a claim is refused where an unfinished job works. It is not saved: a claim ends with its block.
- **The service.** `FtpService` in `app` (type `specialUse`) runs while the state is not `Off`: `FtpServiceHost` starts it. If
  Android refuses or ends it, the server stops and a notification says so.
- **The screen.** `feature:ftp`, over the use cases in `core.domain.ftp`. The folder, the port and the password change only
  while the server is off, since a server that is on keeps the ones it started with; the use cases refuse it otherwise.
  The screen asks for Android 17's `ACCESS_LOCAL_NETWORK` before a start, and for the notification permission. While the
  password shows, the window has `FLAG_SECURE`. The password is in no `toString()` of the state and is never saved with it.

## 5. Trash

Delete moves items into a hidden trash folder on the **same volume**, so trashing is a rename,
never a cross-volume copy. See ADR [0007](adr/0007-trash-format.md).

```
<volume root>/.Trash-hemisphere/
    files/   k7m2q9xd4tbn/holiday.jpg   ← one folder per trashed entry, named by a generated id
    info/    k7m2q9xd4tbn.trashinfo
```

- Each trashed entry gets its own folder in `files/`, named by a random 12-character id, and
  keeps its own name inside it. The info file is named by the same id. Names never collide, the
  info file name never passes the 255-character limit, and no rename is needed: the trash
  operation is one move, which works the same on SAF (`moveDocument` keeps the name).
- The `.trashinfo` file uses the freedesktop.org format. `Path=` is relative to the volume root
  (the spec allows this for trash on removable media), so an SD card restores correctly in
  another device. It also holds `DeletionDate=` and `X-Hemisphere-Version=1`. It is the source
  of truth.
- **Order**: write the info file, create the id folder, then move the entry into it. When a
  volume mounts, the scan repairs a crash between steps: an info file whose id folder is missing
  or empty is deleted with that folder. There is nothing to match by name.
  The id (12 lowercase letters and digits) is saved in the job's cursor before the info file is
  written, and each item runs under the volume's job lock: the scan takes the same lock and skips
  ids an unfinished Trash job claims. An item whose info file cannot be written fails and stays
  where it was; a later step that fails takes back the info file and the id folder.
- `Path=` is UTF-8 percent-encoded per segment (`/` stays the separator); `DeletionDate=` is local
  time to the second, as the spec writes it. An info file of a later version is left alone.
- **Unknown origin**: a card may come from anywhere, so its info files are not trusted. A `Path=` that is
  absolute, has an empty, `.` or `..` segment, or holds one of the app's own names (`.Trash-hemisphere`, the
  temp names), a broken info file, and an id folder with several entries, none of the name in the info file,
  make the item "Unknown origin": it is listed without a path (`TrashItem.origin` is `null`), can be deleted forever and is
  never restored.
- Room keeps an index of every volume's trash for the Trash screen. It is a cache and can be
  rebuilt by scanning `info/` when a volume mounts.
- A `.nomedia` file in the trash folder keeps trashed media out of galleries.
- **Retention** (30 days by default, adjustable) is enforced when a volume mounts and once a day
  while the app runs (`TrashRetention`, a daily task of the mount scan). No background job wakes the device
  for it. It goes by the info files, not the index. One `DeletionDate=` in the future means that the clock is
  or was wrong, so the whole run is skipped and the log says why; an info file or a setting that cannot be
  read stops the run too. A corrupt settings file falls back to the longest choice (90 days). Items an unfinished job claims, and items without a readable
  date or with one from before the app existed (a reset clock), stay. A clock that is wrong but ahead of every
  date cannot be told from a device that was off for long.
- **Empty Trash and delete forever** are one job kind, `DeleteFromTrash`. Its roots are items' id folders, or
  the Trash folder itself with the ids to delete as options, so only what the user saw goes. It builds every
  path from an id and refuses any root that is not `.Trash-hemisphere/files/<id>` or the Trash folder. The id
  folder goes before the info file, and the provider's `delete` never follows a link. When the Trash folder,
  `files/` or `info/` is itself a link, the volume has no Trash and nothing in it is touched. Emptying every volume
  queues one job per volume.
- **Who decides**: Trash is a property of a volume, owned by `core:jobs` (`TrashSupport`), not a
  provider capability. A volume has Trash when its provider has `move`, the volume is a whole
  volume (not a folder granted by hand), and the app can create the trash folder at its root.
  That includes SD cards and OTG drives through SAF on Android 8 to 10
  (`DocumentsContract.moveDocument`, API 24+), so they keep Trash as the design spec promises.
  `core:jobs` also scans each volume's `info/` folder when `VolumeRepository` reports it mounted.
- Volumes without Trash (read-only, providers that cannot move, folders granted by hand, later
  network) delete permanently, with the `danger` dialog and no Undo. The permanent delete refuses the volume
  root and the Trash folder, and is one `provider.delete` per root, which never follows a link.
- **Undo** for delete, move, rename, new folder and new file, and for what a copy or move replaced, is a reverse job
  queued in `core:jobs`:
  - Right before a job's end (done, failed or cancelled) is saved, the queue writes one `undo` row if it changed
    something, with the reverse job's kind, roots and new name, and copies the records it needs to `undo_steps`.
    For more than 1000 roots the reverse claims the folders they are in, so the row stays readable. The row
    before it is deleted, so only the last undoable job is offered. "Clear finished" does not touch it.
  - `UndoLastUseCase` offers it for 10 minutes. Undo of a job that still runs cancels it first, waits for its
    cancel cleanup, and reverses only what it finished. The row is claimed in the transaction that queues the
    reverse job, so a double tap undoes once; it is deleted when that job ends. A reverse job has no Undo.
  - A rename is reversed by a rename, a new folder or file by `UndoNewFolder` or `UndoNewFile` (short jobs), all else by `Undo`, a
    long job that goes through the steps backwards. It puts moved entries back (across volumes as a checked
    copy, then delete), restores trashed ones, sends a copy that replaced a file to Trash and restores that
    file, makes removed source folders again and removes the folders the move made while they are empty (on SAF
    they stay, as a move's source folders do).
  - Before its first change it looks at every step. An entry that is not there as the job left it (kind, size,
    time; a folder only by kind), a taken old name, or a file no longer in Trash fails the job with nothing
    touched. What changes only later is left as it is: that step is a `Failure` record, the rest goes on, and
    the job ends `Failed` and says so. Nothing is overwritten.
  - The daily clean-up of old Trash items skips those a queued or paused reverse job still needs.
  - After a restart or a swapped card it goes on by the volume id alone, as it checks each entry itself.
  - Paths are looked up by name, not by a saved ref, which would follow an entry moved again.
  - Undo of a new folder removes it with `deleteEmptyFolder`, so a file that just arrived in it is safe: a folder
    with anything in it is kept, and the job says so. SAF has no such call, so there the empty folder goes to Trash.
  - Undo of a new file reads its size and deletes it only at 0 bytes, else the job says the file is not empty.
- **Restore** is a job too. Its roots are the items' id folders. It reads the info file again, recreates
  missing parent folders, and moves the entry back in one `move`. If the original path is taken, it shows the
  conflict sheet (Skip, Replace, Keep both); a folder never merges into one that has its name, so that is a
  conflict with Skip and Keep both. The final path is saved right before the move, so a run that died after it
  knows that the item is back. The original path is not a claim of the job, since only the info file knows it:
  a name another job takes meanwhile is a conflict. A finished restore relists every open folder on its volume.

## 6. State, UI and domain layer

We follow Google's guide to app architecture: UI, domain and data layers, with unidirectional
data flow. Two choices go further than the guide (ADR
[0009](adr/0009-strict-mvi-and-domain-layer.md)): the domain layer, optional in the guide, is
required; and the UI layer uses strict MVI, our stricter form of Google's UDF (intents, results
and a pure reducer; the guide itself does not prescribe reducers). Data flows one way, in a loop:

```
 user input (touch or gamepad)
        │
        ▼
 BrowserIntent ──► BrowserViewModel.onIntent ──► use cases (core:domain) ──► data layer
                                                  │
                                                  ▼
                                   BrowserResult (what happened)
                                                  │
                                                  ▼
               reduce(BrowserUiState, BrowserResult) ──► new BrowserUiState
                                                  │
                                                  ▼
             StateFlow<BrowserUiState> ──► composables (stateless) ──► user input
```

### 6.1 UI layer: strict MVI

Each ViewModel has four types, in one package, named after it (`Browser*` for
`BrowserViewModel`, `Trash*` for `TrashViewModel`, and so on):

| Type | What it is |
| --- | --- |
| `BrowserUiState` | One immutable data class: everything the screen shows. |
| `BrowserIntent` | A sealed interface: everything the user can do (`OpenEntry`, `Mark`, `Paste`…). |
| `BrowserResult` | A sealed interface: everything that can change the state (`PlacesChanged`, `Pane`, `Clipboard`…). |
| `reduce(state, result)` | A pure function that returns the new state. |

- **One `BrowserViewModel`** for the whole Browser screen, in both Single and Dual. Paste, "copy
  to the other pane", the clipboard tray and back order all need both panes and the shell at
  once, so they live in one state and change in one reduce:

  ```kotlin
  data class BrowserUiState(
      val shell: ShellState,             // layout mode, active pane, clipboard tray
      val panes: Map<PaneId, PaneState>, // left, right; Single shows only left
  )
  data class PaneState(val tabs: List<TabState>, val activeTab: Int) // 1 to 8 tabs
  data class TabState(val backStack: List<FsPath>, val anchors: Map<EntryKey, Anchor>,
                      val listing: Listing, val selection: Set<EntryKey>)
  ```

  Results that touch one pane are wrapped as `BrowserResult.Pane(paneId, result)`, and the
  browser reducer hands the inner result to a shared `reducePane(PaneState, PaneResult)`, so
  each pane's logic is written and tested once. `PaneResult` (and `PaneIntent`, wrapped the same
  way in `BrowserIntent.Pane`) are nested types, not a second top-level `XxxResult`.
  The last input is not ViewModel state: `core:input` provides it through `LocalInputMode`.
- **Tabs**: each `TabState` holds its back stack, a scroll anchor for each folder on that back
  stack (the focused entry and first visible row; an anchor is dropped when its folder is
  popped, so anchors never outnumber the capped stack) and its selection. A pane holds up to 8 (`tabs/`), told apart by `TabState.id`. Only the tab shown is
  read and watched: a hidden one keeps its rows, and is read again, with those on screen, when it shows. A search belongs to a folder on the back stack (`TabState.searches`), and
  `TabState.rows` is what the list shows: the folder's entries or the search's results, each with its own folder.
  Everything that acts on rows takes them from there. A search is not saved, so it is gone after process death.
- **Large folders**: each tab's listing is an immutable list that only changes when the folder does.
  Selection is a separate set of entry keys in the state, so a Mark changes only that set and
  only the marked row redraws.
- **Intents** go in through one public function, `onIntent(intent)`. A ViewModel has no other
  public function. Type names always carry the ViewModel prefix (`BrowserIntent`), never a bare
  `Intent`, so they are not confused with `android.content.Intent`.
- **The ViewModel** turns each intent into use-case calls and maps what they return to results.
  It does not change state itself.
- **The reducer** is the only place state changes. It is pure: no I/O, no coroutines, no use
  cases, no clock or random values. Anything like that is read before and passed in the result.
- **The base class**: every screen ViewModel extends `MviViewModel` from `core:mvi`, which holds
  the state flow and the only write to it (`emit(result)`). How to add a screen:
  [`templates/screen.md`](templates/screen.md).
- **State** lives in a private `MutableStateFlow(initial)`. Its only write is
  `state.update { reduce(it, result) }`, and it is exposed with `asStateFlow()`. It lives as
  long as the ViewModel, so marks and selection survive the app going to the background. The UI
  collects it with `collectAsStateWithLifecycle`. Results come from intent handling and from
  use-case flows the ViewModel collects in `viewModelScope`; they are internal, not UI events.
- **One-off events** (show a snackbar, open the `danger` delete dialog) are fields in the UI state, as
  Google recommends. The UI sends an intent (`MessageShown`) after it handles one, and the
  reducer clears it. No `Channel`s or `SharedFlow` events.
- **Saved state** that must survive process death (the tab back stacks and scroll anchors, not
  listings or selection) goes in `SavedStateHandle`. The ViewModel builds `initial` from it and
  registers `handle.setSavedStateProvider(KEY) { ... }`, which serializes the current state only
  when Android saves, not on every change. The reducer never writes it. Back stacks are capped
  (section 7) so the saved bundle stays well under the binder limit. Tab history survives
  process death, not a cold start.
- **Anchors** are captured when the user leaves a folder (open, back, breadcrumb), not on every
  scroll or focus move, so scrolling does not go through the reducer.
- **Composables** are stateless below the screen level: they take state and lambdas, with the
  `Modifier` parameter first among the optional parameters (Compose API guidelines).
  `remember` is for UI-only state (scroll, focus, animation).
- **Focus**: `core:designsystem` defines `LocalInputMode` (touch or gamepad); `core:input` sets
  its value at the root from the last input. Every interactive component in `core:designsystem`
  reads it to show or hide the focus ring and the hints.
- **Gamepad**: `MainActivity` hands every key and joystick event to `GamepadInput` (`core:input`). The
  D-pad and left stick stay Android's own focus moves, Ⓐ becomes the D-pad's center key and Ⓑ system
  Back, so any control works without gamepad code. The other buttons become a `GamepadAction`, which a
  screen takes with `OnGamepadAction` (the newest handler is asked first). A menu, dialog or sheet is a
  window of its own: `reportsInput()` on its content sends its keys the same way, without the actions.

### 6.2 Domain layer: use cases

`core:domain` holds the app's rules in plain Kotlin, between the UI and the data layer. Every
ViewModel calls use cases only, never a repository, a provider or the `JobQueue`. This keeps
each rule in one place that is tested on the JVM, and lets features grow without copying logic
between ViewModels.

| Use case | What it does |
| --- | --- |
| `ObserveFolderUseCase` | Streams a folder's entries, sorted and filtered by its saved view settings |
| `CopyEntriesUseCase`, `MoveEntriesUseCase` | Checks the target and enqueues a job |
| `RenameEntryUseCase`, `CreateEntryUseCase` | Checks the name and enqueues a short job |
| `DeleteEntriesUseCase` | Sends entries to Trash; on a volume without Trash it returns "needs confirmation" so the screen shows the `danger` dialog first. A confirmed call deletes for good on any volume. A volume that is gone or cannot be changed is an error, never "no Trash" |
| `RestoreFromTrashUseCase` | Enqueues a restore job |
| `ObserveJobsUseCase`, `ResolveConflictUseCase` | Job progress and conflict answers |
| `ObservePlacesUseCase`, `RequestVolumeGrantUseCase` | The volumes Places lists, with their free space, and "Grant access" on one |
| `ObserveBookmarksUseCase`, `AddBookmarkUseCase`, `RenameBookmarkUseCase`, `RemoveBookmarkUseCase` | The bookmarks Places lists, and changes to them |
| `ObserveCommonFoldersUseCase` | Where Download, Pictures and the other common folders are, for those that exist |
| `ObserveLimitedBrowsingUseCase`, `BrowseWithoutAccessUseCase` | Whether the app can go on without storage access, and the user's choice to do so |
| `ObserveSettingsUseCase`, `SetThemeUseCase`… | Settings |

Rules:

- **Name**: `VerbNounUseCase`. One public `operator fun invoke`, so the call reads as
  `observeFolder(path)`.
- **Shape**: a `suspend fun` that returns a result (`FsResult` or a domain result) for one-shot
  work, or a `Flow` for streams. No callbacks.
- **No state**: a use case holds no mutable fields. It gets its dependencies through an
  `@Inject constructor`, so it needs no Hilt module.
- **ViewModel constructors** take only use cases, `SavedStateHandle` and assisted plain values
  (`@Assisted`, such as an entry id passed by navigation). Never a repository, a provider or the
  `JobQueue`.
- **Main-safe**: blocking or heavy work runs on an injected dispatcher, in the data layer or in
  the use case (sorting a large listing uses `@DefaultDispatcher`).
- **Every action has one**, even when it only passes a call through. A small use case costs a
  file; a ViewModel that reaches past the domain layer costs a rule that is not tested in one
  place.
- A use case may call other use cases. It never depends on a ViewModel or on Android UI types.
- **Packages by area**: `core.domain.files`, `core.domain.jobs`, `core.domain.trash`,
  `core.domain.settings`. Use cases stay in one module because features share them (ADR 0009).

## 7. Navigation

Navigation 3: the back stack is a list we own, which fits panes that each keep their own history.

```
App back stack (app):        [ Access ] ⇢ [ Browser ] → [ Settings ] → [ AccentPicker ]
                                                │
Pane back stacks (browser):  left:  [ /Internal ] → [ /Internal/Download ]
                             right: [ /SD ] → [ /SD/ROMs ] → [ /SD/ROMs/GBA ]
```

- Top-level screens (Browser, Settings, Licenses, Trash, the text editor) are `NavKey`s on the app back stack in `app`. Licenses opens
  from Settings; a license text is state of the Licenses screen, not a key. The editor's key holds the file's path only.
- Access is a gate, not history (HEM-39, ADR 0002): until storage access is granted the stack is
  only `[ Access ]`. Two choices open Browser without it, while there is something to read: a folder or
  card the user picked, and "Not now", which the screen offers when a card can be read
  anyway (some handhelds let every app read the SD card with no permission). That a card can be read is
  never enough by itself. A folder picked in a card the app can already read is the home folder
  (`Volume.pickedFolder`). Nothing is drawn until it is known whether the app can browse. Places then lists internal storage as "Grant access to Internal storage". A change of access replaces the whole stack, so a grant opens Browser and a
  revoke (read again each time the app comes to the foreground) puts Access back. The one exception:
  while the user browses without access by choice, the stack stays when their card is gone or slow to read, also
  after process death, because a card often comes back. Granting access ends that choice. The pane keeps its folder and Places still offers access. `StorageAccess`
  lives in `core:fs` and its `StorageAccessState` in `core:model`, because `core:domain` cannot see
  `core:platform`.
- Each tab keeps its own back stack of `FsPath` in `TabState`, saved across process death
  (section 6.1). History is capped at 50 folders per tab, so saved state stays small.
- When a volume goes away, or can no longer be read, its folders leave the history of every tab. A tab showing one, on screen or not, opens the home
  folder, with a short message when it is on screen; a tab showing another volume keeps its folder, listing and selection.
- Back restores the scroll anchor, so a gamepad user lands on the folder they left, not the
  first row.
- System back and Ⓑ go in this order: leave selection mode if it is on; close the active pane's search; then, only while
  Browser is the top app key, pop the active pane's stack; then pop the app stack. On Settings or
  Trash, back closes that screen.
- Back is history, not "up": after a jump from Places or a breadcrumb, back returns to where the
  user was. Going up one folder is the breadcrumb's parent segment (D-pad up into the
  breadcrumbs, then Ⓐ).
- Dialogs and sheets are Navigation 3 scenes or local state, never separate activities.

## 8. Persistence

| Data | Store | Why |
| --- | --- | --- |
| Settings: theme, accent, Face buttons, density, Trash retention, hidden files shown, view of folders without their own | Preferences DataStore | Small key-value data, observed as `Flow` |
| "Not now" chosen on the access screen | Preferences DataStore, a file of its own (`access`) | Belongs to one install, like the access itself: never backed up, so a reinstall asks again |
| Layout pin per orientation | Preferences DataStore, key includes a device-class id | One backup restores correctly on a phone and a handheld |
| Per-folder view and sort | Room, `user.db` | Many rows, queried by path. One row holds both; a folder that only has its own sort has no view of its own |
| Job queue (jobs, cursors, records, Undo) | Room, `state.db` | Must survive process death |
| Trash index | Room, `state.db` (cache only) | Rebuilt from `.trashinfo` files |
| Bookmarks | Room, `user.db` | One row per folder, by the `EntryKey` of its path without a ref. A bookmark of a card that is out stays. One made in a folder granted by hand is found on its storage once the app can read that (`locate`) |
| `VolumeStore`: SAF grants, ids of volumes without a UUID, later network connections | Room, `volumes.db` in `core:data` | Grants do not move between devices and hold paths; never backed up |
| Report of the last crash | A text file in `core:data`, `crash-report.txt` | Written while the app crashes, so nothing that needs a coroutine. It holds no exception messages, which can name files. Deleted when the user closes it |
| Unsaved text of the editor, and its saves under way | Files in the app's no-backup folder, `text-drafts` and `text-saves` | Can be anything the user wrote, up to 1 MB. Deleted after a save or a discard |
| Previews of files | Pictures in the app's cache folder, `previews` | Android may empty it, and never backs it up |
| FTP server: shared folder, "Allow changes", port, password, uploads that have not ended | Preferences DataStore, a file of its own (`ftp`) | Holds a path and a secret: never backed up. The password is encrypted with an Android Keystore key |
| Network credentials (v1.x) | Encrypted with an Android Keystore key, beside `state.db` | Never backed up |

- Features read settings and saved data only through use cases in `core:domain`, which call the
  repositories in `core:data` and the `JobQueue`. Nothing outside the data layer (`core:data`,
  `core:jobs`) touches DataStore keys or DAOs.
- Room migrations are written and tested from the first release; no `fallbackToDestructiveMigration`.
- Two Room database files: `user.db` (in `core:data`) holds what the user chose (per-folder
  views, bookmarks); `state.db` (in `core:jobs`) holds what the app can rebuild or must not
  restore (the queue, the Trash index).
  Android backup works on whole files, so the split is what makes the rules below possible.
- Backup rules (`dataExtractionRules` on Android 12+, `fullBackupContent` below) are an
  allowlist: only the files named here are backed up, so files added later (logs)
  stay on the device. They live in `app/src/main/res/xml` and `xml-v28`; `BackupRulesTest` checks
  them against the file names in the code.
  - The DataStore settings file: cloud backup and device-to-device transfer. It holds no paths.
  - `user.db` with its `-wal` and `-shm` files: device-to-device transfer only, never cloud
    backup, because it holds folder paths (ADR [0008](adr/0008-privacy.md)). Android 8.x cannot
    limit a rule to device-to-device (that flag needs Android 9), so there `user.db` is not
    backed up at all.
  - `state.db`, `volumes.db`, the `access` and `ftp` DataStore files, the crash report, the editor's drafts and the encrypted credentials: never backed up.

## 9. Dependency injection

Hilt. Each data-layer module (`core:fs`, `core:jobs`, `core:data`, `core:ftp`, `core:archive`) exposes interfaces, keeps
its implementations `internal`, and has one Hilt `@Module` that binds them. Use cases in `core:domain`
are public classes with an `@Inject constructor` and need no module. `app` is the only
`@HiltAndroidApp`. ViewModels use `@HiltViewModel` and are created with `hiltViewModel()`.
Dispatchers are injected (`@IoDispatcher`, `@DefaultDispatcher`), never hard-coded, so tests can
swap them.

## 10. Testing

| Layer | Tool | Runs where |
| --- | --- | --- |
| Reducers | JUnit 4: given a state and a result, check the new state. No coroutines, no fakes. | JVM (`./gradlew test`) |
| Use cases | JUnit 4, `kotlinx-coroutines-test`, Turbine, with fakes: `InMemoryProvider`, a fake `JobQueue`, fake repositories | JVM (`./gradlew test`) |
| ViewModels | Same tools: send intents, check the `StateFlow`. Real use cases over fake data sources, no mocks. | JVM (`./gradlew test`) |
| `core:fs`, `core:jobs` | JUnit 4, `kotlinx-coroutines-test`, Turbine, `InMemoryProvider` | JVM (`./gradlew test`) |
| Layer rules | Konsist architecture tests: ViewModels take only use cases, use-case naming, no `android.*` in `core:domain` | JVM (`./gradlew test`) |
| `core:data` | Room in-memory database, migration tests | JVM with Robolectric |
| Components and screens | Roborazzi screenshots: component × {light, dark, AMOLED} × {phone, handheld} × {touch, gamepad} | JVM with Robolectric |
| Providers against real storage | Instrumented tests | Emulator (`env-emulator`) |
| Gamepad on real handhelds | Manual checklist | Device (`env-device`) |
| Large folders | Macrobenchmark: 10,000 entries, first rows under 300 ms on a low-end handheld | Device (`env-device`), before each release |

A bug fix starts with a failing test that shows the bug, at the lowest layer in this table that
can show it.

## 11. Other decisions

| Topic | Decision | ADR |
| --- | --- | --- |
| Storage permission | All-files access on Android 11+, legacy permission on 8 to 10 | [0002](adr/0002-storage-permission.md) |
| Distribution | GitHub Releases and F-Droid for the MVP, Play later | [0003](adr/0003-distribution.md) |
| Archive libraries | Commons Compress and libarchive, no unRAR | [0004](adr/0004-archive-libraries.md) |
| Privacy | No telemetry, no crash service; the app sends no data anywhere by itself | [0008](adr/0008-privacy.md) |
| FTP server | Apache FtpServer on the local network, off by default; the one use of `INTERNET` | [0010](adr/0010-ftp-server.md) |
| UI and domain layers | Strict MVI per screen; ViewModels call use cases only | [0009](adr/0009-strict-mvi-and-domain-layer.md) |
| Package ID | `io.github.ctorres345.hemisphere` | design-system.md, open items (updated in HEM-2) |
