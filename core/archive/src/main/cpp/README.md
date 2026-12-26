# The rar unpacker

`rar.c` joins `RarUnpacker.kt` to [libarchive](https://github.com/libarchive/libarchive), which unpacks rar files
(ADR 0004). `config.h` tells libarchive about the system.

`libarchive/` is an unchanged part of the release named in its `archive.h` (`ARCHIVE_VERSION_ONLY_STRING`): the two rar
readers and what they need, and nothing for other formats. It has no code of RARLAB's unRAR, and must never get any.

`./tools/libarchive/update.sh <version>` replaces the files with those of another release. Then:

1. If a file includes a new one, the build says so: copy that one too.
2. Set the version in `config/aboutlibraries/libraries/libarchive.json` (`checkLicenses` fails until it is the same), and
   compare the notices at the top of the files with `config/aboutlibraries/licenses/BSD-2-Clause.json`.
3. Run `./gradlew check`.

The `libarchive` workflow fails once a week when there is a newer release. Take it soon: this code reads files from
anywhere, and most releases fix a crash in one of the readers.
