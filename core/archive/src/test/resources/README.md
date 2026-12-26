Archives that Commons Compress can read but not make, made with 7-Zip 23.01 and GNU tar 1.35. All dates are
2020-09-13T12:26:40Z.

| File | How it was made |
| --- | --- |
| `solid.7z` | `7z a -snl -ms=on solid.7z b a zero link empty`: 7 text files in one run, an empty file, a link, an empty folder |
| `solid-open-list.7z` | `7z a -ms=on -mhc=off solid-open-list.7z a`: 4 text files in one run, and a list that is not packed |
| `locked.7z`, `locked-names.7z` | `7z a -psecret locked.7z a`, the second one with `-mhe=on` |
| `ppmd.7z` | `7z a -m0=PPMd ppmd.7z a`: a method Commons Compress does not know |
| `half-unknown.7z` | `ppmd.7z`, then `7z a -m0=LZMA2 half-unknown.7z b` |
| `bcj2.7z` | A program packed with `-m0=BCJ2`, which has four streams |
| `sparse-gnu.tar.xz`, `sparse-pax.tar.xz` | `tar -S`, `--format=gnu` and `pax`, of 3 MiB of zeros with an `x` at byte 2,000,000 |
| `sparse-many.tar.xz` | `tar -S --format=pax` of 1,638,400 bytes of zeros with an `x` at every 8,192nd, and a file behind it |
| `sparse-long-name.tar.xz` | `tar -S --format=gnu` of a file with a name of 150 letters and an `x` at each of 41 places |
| `sparse-bomb.tar.xz` | `tar -S` of 3 GiB without any data |
