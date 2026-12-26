# `:core:archive`

Reads archives: what they hold, and the bytes of each file. Only zip so far.

What this module owns and may depend on: [docs/architecture.md §2](../../docs/architecture.md#2-modules).
The module-graph check (`./gradlew checkModuleGraph`) fails on any other dependency.

Another format is one `ArchiveFormat`, named in `ArchiveModule` for its `ArchiveType` (`core:model`). It only
lists entries as the archive has them. `Archives` checks every format's list the same way: unsafe paths, links, zip
bombs, and that a file holds exactly the bytes its list says. `ArchivesTest` pins those rules on a made-up format, so
they hold for the next one too; its own test has what only that format can get wrong. No type of the library a format
reads with is seen outside its file.
