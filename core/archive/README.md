# `:core:archive`

Reads archives: what they hold, and the bytes of each file. Zip, 7z, rar, tar (also packed with gzip, bzip2 or xz) and
single gz, bz2 and xz files.

What this module owns and may depend on: [docs/architecture.md §2](../../docs/architecture.md#2-modules).
The module-graph check (`./gradlew checkModuleGraph`) fails on any other dependency.

Another format is one `ArchiveFormat`, named in `ArchiveModule` for its `ArchiveType` (`core:model`). It only
lists entries as the archive has them. `Archives` checks every format's list the same way: unsafe paths, links, zip
bombs, and that a file holds exactly the bytes its list says. `ArchivesTest` pins those rules on a made-up format, so
they hold for the next one too. `EveryFormatTest` runs the same cases on real archives of each type; a format's own test
has what only it can get wrong. No type of the library a format reads with is seen outside its file, except for the
failures `readingArchive` names.

A format whose files are packed as one describes them as `FileRuns` and reads them through `RunReader`, which finds a way
to give them in any order (architecture §3 "Files packed as one").

Rar is unpacked by native code, [libarchive](src/main/cpp/README.md). The unit tests run it too, built with the
computer's own C compiler (`cc`). `RarOnDeviceTest` runs the build for phones, and is not part of `./gradlew check` or
CI. Run it on an emulator before a change to `src/main/cpp`: `./gradlew :core:archive:connectedDebugAndroidTest`.
