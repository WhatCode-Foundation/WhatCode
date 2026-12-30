package com.whatcode.explorer.logic

import java.util.Locale

/** The kinds of the chips under the explorer's search field. No Android here (unit tested). */
enum class SearchKind(val extensions: Set<String>) {
    FOLDER(emptySet()),
    APK(setOf("apk", "apks", "xapk")),
    ARCHIVE(setOf("zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz", "zst", "jar", "aar")),
    AUDIO(setOf("mp3", "wav", "ogg", "flac", "m4a", "aac", "opus")),
    DOCUMENT(setOf("txt", "pdf", "md", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "epub", "csv")),
    IMAGE(setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "heic")),
    VIDEO(setOf("mp4", "mkv", "webm", "avi", "mov", "3gp"));

    fun matches(name: String, isDir: Boolean): Boolean =
        if (this == FOLDER) isDir else !isDir && name.substringAfterLast('.', "").lowercase(Locale.ROOT) in extensions
}
