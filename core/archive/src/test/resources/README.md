Archives that Commons Compress can read but not make, made with 7-Zip 23.01 and GNU tar 1.35. All dates are
2020-09-13T12:26:40Z.

| File | How it was made |
| --- | --- |
| `solid.7z` | `7z a -snl -ms=on solid.7z b a zero link empty`: 7 text files in one run, an empty file, a link, an empty folder |
| `solid-open-list.7z` | `7z a -ms=on -mhc=off solid-open-list.7z a`: 4 text files in one run, and a list that is not packed |
| `locked.7z`, `locked-names.7z` | `7z a -psecret locked.7z a`, the second one with `-mhe=on` |
| `locked.zip`, `locked-streamed.zip` | Info-ZIP 3.0, `zip -P secret locked.zip a.txt`, the second one written to a pipe (`zip -P secret - a.txt`) |
| `ppmd.7z` | `7z a -m0=PPMd ppmd.7z a`: a method Commons Compress does not know |
| `half-unknown.7z` | `ppmd.7z`, then `7z a -m0=LZMA2 half-unknown.7z b` |
| `bcj2.7z` | A program packed with `-m0=BCJ2`, which has four streams |
| `sparse-gnu.tar.xz`, `sparse-pax.tar.xz` | `tar -S`, `--format=gnu` and `pax`, of 3 MiB of zeros with an `x` at byte 2,000,000 |
| `sparse-many.tar.xz` | `tar -S --format=pax` of 1,638,400 bytes of zeros with an `x` at every 8,192nd, and a file behind it |
| `sparse-long-name.tar.xz` | `tar -S --format=gnu` of a file with a name of 150 letters and an `x` at each of 41 places |
| `sparse-bomb.tar.xz` | `tar -S` of 3 GiB without any data |
| `iso-both.iso.xz` | genisoimage 1.1.11, `-R -J -joliet-long`, of `1/2/3/4/5/6/7/8/9/deep.txt`, `a long name ` seven times and `é.txt`, `empty`, `link`, `noending` and `readme.txt` |
| `iso-joliet.iso.xz`, `iso-plain.iso.xz` | The same with `-J -D`, and with `-D` only |
| `iso-xorriso.iso.xz` | The same made by xorriso 1.5.6, `-as mkisofs -R` |

Rar files, which no free program makes: rar 4.20 made the `rar4` ones and rar 7.00 the `rar5` ones, both with
`TZ=UTC`, from `a.txt` (`seq 5 3000`), `zero` (empty), `b/numbers.txt` (`seq 1 4000`), `日本/é.txt` (`seq 1 50`), `link`
(to `a.txt`) and `empty` (a folder), in that order. The locked and `blake2` ones hold only `a.txt`.

| File | How it was made |
| --- | --- |
| `rar4.rar`, `rar5.rar` | `rar a -ds -ol` |
| `rar4-solid.rar`, `rar5-solid.rar` | the same with `-s` |
| `rar4-text.rar` | `rar a -ds -m5 -mct+ -mcd- -mca- -mcc- -mce- -mci-`: the way to pack that is meant for text (PPMd), alone |
| `rar4-set.part01.rar` and on | `rar a -ds -v3000b` |
| `rar4-old-set.rar`, `.r00` and on | the same with `-vn`, for the old names |
| `rar5-set.part01.rar` and on | `rar a -ds -s -v1000b` |
| `rar4-locked.rar`, `rar5-locked.rar` | `rar a -psecret`, and with `-hpsecret` for `-locked-names` |
| `rar5-blake2.rar` | `rar a -htb -m0`: another checksum in place of CRC-32, and not packed, so only that shows a changed byte |
