# Code guidelines

Status: **accepted** (HEM-2, 2026-11-17).

Each rule says where it comes from: a section of [`architecture.md`](architecture.md) (`arch §n`),
an ADR, or [`design-system.md`](design-system.md) (`design §n`). The last column says what checks
it. "Review" means a reviewer checks it by hand;
anything a linter can check is left to the linter and listed only once here.

## Modules and boundaries

| Rule | From | Checked by |
| --- | --- | --- |
| A `feature:*` module never depends on another `feature:*` module. | arch §2 | Module-graph check task |
| `core:domain`, `core:fs`, `core:jobs`, `core:data`, `core:ftp`, `core:archive` and `core:mvi` have no Compose dependency. | arch §2 | Module-graph check task |
| Outside `core:fs`, no `java.io.File`, `java.nio.file.Path`, path strings or `content://` URIs. Use `FsPath`. The only exception is passing `ShareUriProvider.shareableUri` straight into an `Intent`. | ADR 0006 | Detekt `ForbiddenImport` for the types; review for strings and URIs |
| Check `provider.capabilities`, never the provider's type (`is SafProvider`). | arch §3 | Review |
| A `feature:*` module depends only on `core:domain`, `core:designsystem`, `core:input`, `core:mvi` and `core:platform`. `core:domain` exposes only `core:model` as `api`. | arch §2 | Module-graph check task |
| `core:domain` code imports nothing from `android.*` or Compose. | arch §2 | Konsist test |
| Each data-layer module (`core:fs`, `core:jobs`, `core:data`, `core:ftp`, `core:archive`) exposes interfaces; its implementations are `internal`. | arch §9 | Review |

## Errors

| Rule | From | Checked by |
| --- | --- | --- |
| `core:fs` returns `FsResult`; no exception crosses the module boundary. Catch inside the provider and map to `FsError`. | arch §3 | Review |
| Never catch `CancellationException` without rethrowing it; it is the only exception that crosses the `core:fs` boundary. | arch §3 | Detekt `SuspendFunSwallowedCancellation`, review |
| Every `FsError` shown to the user has a message and, where possible, an action (Retry, Grant access). No raw exception text in the UI. | arch §3 | Review |
| A failed or cancelled copy leaves no file under the final name, and its temp file is deleted. | arch §4 | `core:jobs` tests |

## UI layer (strict MVI)

| Rule | From | Checked by |
| --- | --- | --- |
| Each ViewModel has one immutable `XxxUiState`, one top-level sealed `XxxIntent`, one top-level sealed `XxxResult` and one pure `reduce(state, result)`; sub-parts (`PaneResult`) are nested inside them. | arch §6 | Konsist test, review |
| Input reaches a ViewModel only through `onIntent(intent)`; a ViewModel has no other public function. | arch §6 | Konsist test |
| Every screen ViewModel extends `MviViewModel` (`core:mvi`) and changes state only through its `emit`. New screens start from [`templates/screen.md`](templates/screen.md). | arch §6 | Konsist test, review |
| State changes only in `reduce`. It does no I/O, starts no coroutines, calls no use case and reads no clock. | arch §6 | Review, reducer tests |
| State is a private `MutableStateFlow` whose only write is `update { reduce(it, result) }`, exposed with `asStateFlow()` and collected with `collectAsStateWithLifecycle`. | arch §6 | Review |
| State that must survive process death is saved through `SavedStateHandle.setSavedStateProvider`, never written by the reducer. Listings and selection are not saved. | arch §6 | Review |
| Cross-pane state (clipboard, active pane, both panes) lives in one `BrowserUiState`; pane logic is a shared `reducePane`. | arch §6 | Review |
| One-off events are state fields the UI clears with an intent; no `Channel` or `SharedFlow` for UI events. | arch §6 | Review |
| Intent types carry the ViewModel prefix (`BrowserIntent`), never a bare `Intent`. | arch §6 | Konsist test |
| Composables below screen level are stateless: state in, lambdas out. A `Modifier` parameter comes first among optional parameters. | arch §6 | Compose lint rules (slack/compose-lints) |
| No ViewModel passed into a non-screen composable. | arch §6 | Compose lint rules |

## Domain layer

| Rule | From | Checked by |
| --- | --- | --- |
| A ViewModel's constructor takes only use cases, `SavedStateHandle` and `@Assisted` plain values: never a repository, provider, `JobQueue` or DAO. | arch §6 | Konsist test (and the module graph: those types are not on a feature's classpath) |
| A use case is named `VerbNounUseCase`, has one public `operator fun invoke` and no mutable fields. | arch §6 | Konsist test |
| A use case returns a result from a `suspend fun` or a `Flow`; no callbacks. | arch §6 | Review |
| Use cases are main-safe: blocking or heavy work runs on an injected dispatcher. | arch §6 | Review, tests with `StandardTestDispatcher` |
| Dispatchers are injected (`@IoDispatcher`), never `Dispatchers.IO` in app code. | arch §9 | Detekt `InjectDispatcher` |

## Design system and input

| Rule | From | Checked by |
| --- | --- | --- |
| UI code uses tokens only: no raw colors, `dp`/`sp` literals or font values outside `core:designsystem`. | design §5–7 | Detekt `ForbiddenMethodCall` on `Color(...)`, review for sizes |
| Every interactive element has a gamepad focus state, using the shared focus ring from `core:designsystem`. | design §3 | Roborazzi screenshots in gamepad mode, review |
| Every interactive element is reachable with the D-pad in a predictable order, with no focus trap. | design §3 | Robolectric focus tests, manual gamepad pass |
| Touch targets are at least 48dp in touch mode. | design §7 | Compose widens a smaller control's touch area to 48dp; review that neighbours do not overlap it |
| Semantic states (danger, warning, success, selection) carry an icon and a text label, never color alone. | design §5 | Review |
| Gamepad buttons go through `core:input` actions, never raw `KEYCODE_BUTTON_*` checks in features. | design §3 | Konsist test for `KEYCODE_BUTTON_` references in `feature:*`, review |
| Long file names are cut in the middle with the shared text component. | design §6 | Review |

## Jobs and Trash

| Rule | From | Checked by |
| --- | --- | --- |
| Copy, move, delete, rename, new folder and new file always go through a use case that enqueues a job on `JobQueue`, never a direct provider call. | arch §4 | Review, Konsist test |
| A rename's conflict check skips the entry being renamed; a case-only rename goes through a `.hemisphere-rename-*` temp name that cleanup never deletes, and an orphaned one is renamed back to a visible name. | arch §4 | `core:jobs` tests on a case-insensitive `InMemoryProvider` |
| `JobQueue.enqueue` refuses a job whose paths overlap an unfinished job's (same path, ancestor or descendant). | arch §4 | `core:jobs` tests |
| Code that must seek while writing uses `ScratchSpace`, never `File` or `createTempFile`. | arch §3 | Detekt `ForbiddenMethodCall` on the `createTempFile` variants and `ForbiddenImport` on `java.io.File`, both excluding `core:fs`; review |
| Delete on a volume with Trash goes to Trash; permanent delete only from the Trash screen, from Delete forever, or on volumes without Trash, with the `danger` dialog. | arch §5 | `core:jobs` tests |
| A move inside one volume uses `move` when the provider has the `move` capability; copy plus delete only otherwise. | arch §4 | `core:jobs` tests |
| A job stores its roots and a path cursor, never one row per file up front; records and the cursor are written in one transaction. | arch §4 | `core:jobs` tests, review |
| Each trashed entry goes in its own `files/<id>/` folder with its own name; the info file is written before the move. | arch §5 | `core:jobs` tests |

## Persistence

| Rule | From | Checked by |
| --- | --- | --- |
| Every Room schema change ships a migration and a migration test. No destructive fallback. | arch §8 | Room schema export in CI, tests |
| Features read settings and saved data only through use cases; only the data layer (`core:data`, `core:jobs`) touches DataStore keys or DAOs. | arch §8 | Module-graph check task, review |

## Privacy and dependencies

| Rule | From | Checked by |
| --- | --- | --- |
| No analytics, crash service, Firebase or Play Services. No permission that is not in the list of `ManifestRules` (`build-logic`). | ADR 0008, 0010, 0003 | Manifest check in CI, review |
| The app connects to no other machine. Only `core:ftp` opens a socket, and only while the user has the FTP server on. | ADR 0010 | Review |
| Every new library is GPLv3-compatible; its license is named in the PR. | ADR 0004 | The build fails on a license not on the allow-list; `checkLicenses` fails on a shipped library missing from the app's list ([licenses.md](agents/licenses.md)); review for compatibility |
| Never log file names or paths at info level or higher in release builds. | ADR 0008 | Review |

## Naming

| Rule | From | Checked by |
| --- | --- | --- |
| Use the words in [`GLOSSARY.md`](../GLOSSARY.md) for types and UI copy (`Pane`, `Volume`, `Job`, `Trash`), not their synonyms. | GLOSSARY | Review |
| Packages follow modules: `io.github.ctorres345.hemisphere.core.fs`, `...feature.browser`. | arch §2 | Review |
| Formatting and the rest of Kotlin style. | Kotlin coding conventions | ktlint |

## Tests

| Rule | From | Checked by |
| --- | --- | --- |
| Every reducer has plain JUnit tests; every use case and ViewModel has JVM tests with fakes (`InMemoryProvider`, fake `JobQueue`, fake repositories) and `runTest`. No mocking library for our own types. | arch §10 | `./gradlew test` in CI |
| `core:fs` and `core:jobs` have JVM tests using `InMemoryProvider` and `runTest`. Fakes live in `core:testing` and `core:fs-testing` (`InMemoryProvider`, the provider contract suite), used only from test source sets; the data layer takes `core:fs-testing` directly. | arch §10 | `./gradlew test` in CI |
| Robolectric tests pin an SDK of 34 or lower: `@Config(sdk = [34])` by default, an older one for that version's behavior. Robolectric 4.17 needs Java 21 for API 36 and up, and the build runs on JDK 17 (`gradle/gradle-daemon-jvm.properties`). | arch §10 | The test fails with no pinned SDK |
| Equality, selection, conflict checks and database lookups use `EntryKey`, never the path's string form. | arch §3 | Review, `core:model` tests |
| Each shared component has a Roborazzi test in light, dark and AMOLED; phone and handheld; touch and gamepad. | design §11 | Roborazzi in CI |
| A bug fix starts with a failing test that shows the bug. | arch §10 | Review |
| A 10,000-entry folder shows its first rows in under 300 ms on a low-end handheld. | arch §3 | Macrobenchmark before each release |
