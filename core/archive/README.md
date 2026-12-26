# `:core:archive`

Reads archives: what they hold, and the bytes of each file. Zip, 7z, rar, tar (also packed with gzip, bzip2 or xz),
disc images (ISO 9660) and single gz, bz2 and xz files. It also makes zips: `newZip` gives a new zip as a stream, packed as it is read.

What this module owns and may depend on: [docs/architecture.md §2](../../docs/architecture.md#2-modules).
The module-graph check (`./gradlew checkModuleGraph`) fails on any other dependency.

`ArchiveVolumes` shows the inside of an archive as a read-only volume, for looking inside one (architecture §3).

Another format is one `ArchiveFormat`, named in `ArchiveModule` for its `ArchiveType` (`core:model`). It only
lists entries as the archive has them. `Archives` checks every format's list the same way: unsafe paths, links, zip
bombs, and that a file holds exactly the bytes its list says. `ArchivesTest` pins those rules on a made-up format, so
they hold for the next one too. `EveryFormatTest` runs the same cases on real archives of each type; a format's own test
has what only it can get wrong. No type of the library a format reads with is seen outside its file, except for the
failures `readingArchive` names.

A format whose files are packed as one describes them as `FileRuns` and reads them through `RunReader`, which finds a way
to give them in any order (architecture §3 "Files packed as one").

Files locked with a password: those of a zip are read with zip4j (`LockedZipFile.kt`), a 7z by Commons Compress, a rar not at
all. `ArchivePasswords` holds the passwords that were right, in memory only (architecture §3 "Passwords"). Whether one
is right is checked in `Archives`, the same way for every format.

Rar is unpacked by native code, [libarchive](src/main/cpp/README.md). The unit tests run it too, built with the
computer's own C compiler (`cc`). `RarOnDeviceTest` runs the build for phones, and is not part of `./gradlew check` or
CI. Run it on an emulator before a change to `src/main/cpp`: `./gradlew :core:archive:connectedDebugAndroidTest`.

What an archive says about itself is a claim, and a small file can ask for a lot. Each format refuses that before it
takes the memory or the time: `sevenZipListSize` for the list of a 7z, `checkSevenZipKeys` for its passwords,
`DictionaryBudget` for 7z and xz, the headers of a tar, `PackedInput` for what comes before the first unpacked byte,
and `RunReader` for data that would be unpacked again and
again. The limits have room for what 7-Zip, GNU tar and gzip make.
