package com.whatcode.files

import android.content.ContentResolver
import android.net.Uri
import java.io.File

/**
 * Whether an address that a file picker gave back may be opened. A picker is another app, so it could answer
 * with a `file:` address or one of our own providers and have the app read or overwrite its private files.
 */
internal fun isSafeToOpen(uri: Uri, ownPackage: String): Boolean {
    if (uri.scheme != ContentResolver.SCHEME_CONTENT) return false
    val authority = uri.authority?.substringAfterLast('@') ?: return false
    if (authority == ownPackage || authority.startsWith("$ownPackage.")) return false
    return !File(uri.path.orEmpty()).normalize().path.startsWith("/data")
}
