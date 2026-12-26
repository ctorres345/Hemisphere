---
status: accepted
---

# Apache Commons Compress for zip, 7z and tar; zip4j for zips with a password; libarchive for reading RAR; no unRAR

The app is GPL-3.0-or-later, so every library must be GPLv3-compatible. Apache Commons Compress
(Apache 2.0) creates and extracts zip, 7z and tar (7z uses XZ for Java, 0BSD since 1.10, public domain before).
libarchive (BSD-2-Clause) reads RAR4 and RAR5 and is used only for RAR extraction, through a
small JNI wrapper in `core:archive`. zip4j (Apache 2.0) reads the locked files of a zip.

## Considered options

- **RARLAB unRAR source, and wrappers under its license (such as junrar).** The unRAR license
  forbids using the code to recreate the RAR compression algorithm. The FSF lists it as non-free
  and GPL-incompatible. Rejected: we could not ship it in a GPL app, and RAR support would be
  dropped after release.
- **7-Zip / p7zip native code.** Mostly LGPL, but its RAR code carries the unRAR restriction.
  Rejected for the same reason.

- **libarchive for disc images (ISO 9660) too.** The plan of HEM-134. Rejected when it was built: the format is a few
  fixed tables, and names, folders and sizes read from a file someone else made are what we keep out of native code.
  `IsoFormat` reads them in Kotlin, the unit tests run it, and it is checked like every other format. Discs with only
  UDF are refused with a message (`FsError.Unsupported`).

- **libarchive for zips with a password** (HEM-135). Commons Compress cannot unlock them. libarchive could, but only
  with a cryptography library, and our build has none: that is a second piece of native code to ship and to keep up to
  date. zip4j is plain Java, has no dependencies, and unlocks the old way (ZipCrypto) and AES. We use it for the locked
  files only; the list of the zip, and its checks, stay with Commons Compress. 7z with a password needs nothing new:
  Commons Compress unlocks it.

## Consequences

- RAR is extract-only, and libarchive cannot unpack every kind. These are refused whole with a clear message
  (`FsError.Unsupported`), and the release notes list them: solid archives of RAR 4 and older, archives from
  before RAR 2.9 (2002), and RAR 5 archives with a dictionary over 64 MB or the packing that RAR 7 added.
  On a 32-bit device also RAR 5 archives that hold a file of 2 GB or more.
  A RAR with a password cannot be opened either and says so (`FsError.PasswordNotSupported`): libarchive has no code for
  it.
- One kind only shows while it is unpacked: RAR 4 with its text compression forced on (`-mct+`). libarchive fails on
  some of those files, and they are reported as damaged. RAR's own settings do not make them: at every level, 9,883
  files packed with RAR 4.20 came out right.
- Creating RAR files is not possible with any free library.
- libarchive is native code: the ticket that adds RAR to `core:archive` builds it with the
  NDK for every ABI we ship. Dependabot does not see it, so the weekly `libarchive` workflow fails when there is a
  newer release.
