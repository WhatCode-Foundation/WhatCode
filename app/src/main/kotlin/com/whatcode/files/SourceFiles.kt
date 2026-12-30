package com.whatcode.files

/**
 * Reads, writes and makes files of folders in Termux and on servers, by their [FolderAddress]. Every call blocks, so it
 * is made off the main thread. No Android here.
 */
interface SourceFiles {
    /** The whole file, or null when it cannot be read or is longer than [max]. */
    fun read(address: String, max: Long): ByteArray?

    /** Replaces the file with [bytes]; false when that failed. */
    fun write(address: String, bytes: ByteArray): Boolean

    /** Makes an empty file or folder at [path] of [source]. Throws with the reason when it cannot, or one is there. */
    fun create(source: FolderSource, path: String, isDir: Boolean)
}
