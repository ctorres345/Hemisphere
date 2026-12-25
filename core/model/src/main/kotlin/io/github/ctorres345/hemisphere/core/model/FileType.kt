package io.github.ctorres345.hemisphere.core.model

/** What an entry is, as far as its icon goes (docs/design-system.md §5, File-type colors). */
enum class FileType {
    Folder,
    Image,
    Video,
    Audio,
    Archive,
    Apk,
    Rom,
    Document,
    Code,
    Other,
}

/**
 * The type of this entry, from its kind and the end of its name: a guess for the icon, never a reason to open
 * or refuse a file. An ending with more than one meaning takes the one a handheld is likelier to hold, so an
 * `.iso` is a game.
 */
val Entry.fileType: FileType
    get() =
        when (kind) {
            Entry.Kind.Folder -> FileType.Folder
            Entry.Kind.File -> TYPE_OF_EXTENSION[name.substringAfterLast('.', "").lowercase()] ?: FileType.Other
        }

private val TYPE_OF_EXTENSION: Map<String, FileType> =
    listOf(
        FileType.Image to "jpg jpeg png gif webp bmp svg heic heif avif tif tiff ico psd dng raw",
        FileType.Video to "mp4 mkv webm avi mov m4v 3gp mpg mpeg wmv flv ts m2ts ogv",
        FileType.Audio to "mp3 flac ogg oga opus wav m4a aac wma aiff aif mid midi m3u m3u8",
        FileType.Archive to "zip 7z rar tar gz tgz bz2 xz zst lz4 jar",
        FileType.Apk to "apk apks apkm xapk aab",
        FileType.Rom to
            "gb gbc gba nds 3ds cia nes fds sfc smc n64 z64 v64 gcm rvz wbfs wad xci nsp vb " +
            "sms gg gen smd 32x sg cdi gdi chd cue iso cso pbp vpk pce ngp ngc ws wsc a26 a52 a78 lnx",
        FileType.Document to "pdf txt md rtf doc docx odt xls xlsx ods csv ppt pptx odp epub mobi azw3 cbz cbr log",
        FileType.Code to
            "json xml yaml yml toml ini cfg conf html htm css js kt kts java py rb go rs c h cpp hpp cs " +
            "swift sh bat sql",
    ).flatMap { (type, extensions) -> extensions.split(' ').map { it to type } }.toMap()
