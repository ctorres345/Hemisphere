# Licenses of shipped libraries

Settings › Open-source licenses lists every library a release ships, with its license text, offline.
The build makes that list, so adding or updating a library usually needs nothing here.

- `listLibraryLicenses` (AboutLibraries plugin) writes the list from `releaseRuntimeClasspath` into the APK's
  assets. It never uses the network: license texts come from `config/aboutlibraries/licenses/`.
- `checkLicenses`, part of `./gradlew check`, compares the list with the library files the release ships.
- The setup is `LicensesConvention.kt` in `build-logic/`.

libarchive is built from source in `core:archive`, so it is in no classpath: it is listed by
`config/aboutlibraries/libraries/libarchive.json`, and `checkLicenses` compares that with the version in its
`archive.h`. The font is a file in `core:designsystem`, listed by
`config/aboutlibraries/libraries/atkinson-hyperlegible-next.json`; nothing compares its version. The check also fails when a file of our native code says that it is from unRAR.

## When the build fails

| Message | What to do |
| --- | --- |
| "Detected usage of not allowed licenses" | Check that the license is compatible with GPLv3 (ADR 0004). If it is, add its id to the allow-list in `LicensesConvention.kt` and its text as below. If it is not, do not use the library. |
| "Detected libraries without license information" | Find the license in the library's repository and add `config/aboutlibraries/libraries/<name>.json` with its `uniqueId` (`group:name`) and `licenses`. |
| "... has no text" | Add `config/aboutlibraries/licenses/<id>.json` with `hash` and `spdxId` (both the SPDX id), `name`, `url` and `content`. |
| "... ships but is not listed" | The generator missed it. For `org.libarchive:libarchive`, set the version in its file in `config/aboutlibraries/libraries/`. For others, look at the AboutLibraries version first: version 14 left `lifecycle-viewmodel` out. A local `.jar` or `.aar` is never listed; use a Maven library. |

Some Apache libraries come with a NOTICE file, which must ship too. Nothing checks this. `jakarta.inject-api`
has one, and the build keeps it in the APK as `META-INF/NOTICE.md`. Android's build drops `META-INF/NOTICE` and
`NOTICE.txt`, so the `packaging` rule in `app` joins every `NOTICE.txt` (Commons Compress and the Commons
libraries it uses) into one, and every `NOTICE` (Apache FtpServer and MINA) into another.

BSD, 0BSD and MIT texts name their copyright holder. They are allowed per library, not for all, because each
library needs the text with its own name in it.
