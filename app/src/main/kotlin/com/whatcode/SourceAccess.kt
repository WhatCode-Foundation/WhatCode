package com.whatcode

import android.content.Context
import com.whatcode.files.FolderAddress
import com.whatcode.files.FolderSource
import com.whatcode.files.SourceFiles
import com.whatcode.remote.RemoteException
import com.whatcode.remote.RemoteSession
import com.whatcode.remote.Transfer
import com.whatcode.remote.remoteLink
import com.whatcode.remote.remoteStore
import com.whatcode.termuxfiles.TermuxFilesScreen
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException

/** [SourceFiles] over the Termux file server and the saved server connections. */
internal class SourceAccess(private val context: Context, private val termux: () -> TermuxFilesScreen) : SourceFiles {

    override fun read(address: String, max: Long): ByteArray? = runCatching {
        when (val target = FolderAddress.parse(address)) {
            is FolderAddress.Target.TermuxFile -> termux().readNow(target.path, max)
            is FolderAddress.Target.RemoteFile -> session(target.connectionId).run(retry = true) { client ->
                val size = client.stat(target.path)?.size
                if (size == null || size > max) {
                    null
                } else {
                    val out = ByteArrayOutputStream()
                    client.download(target.path, out, Transfer.NONE)
                    out.toByteArray().takeIf { it.size <= max }
                }
            }
            null -> null
        }
    }.getOrNull()

    override fun write(address: String, bytes: ByteArray): Boolean = runCatching {
        when (val target = FolderAddress.parse(address)) {
            is FolderAddress.Target.TermuxFile -> termux().writeNow(target.path, bytes)
            is FolderAddress.Target.RemoteFile -> {
                session(target.connectionId).run { it.upload(target.path, ByteArrayInputStream(bytes), Transfer.NONE) }
                true
            }
            null -> false
        }
    }.getOrDefault(false)

    override fun create(source: FolderSource, path: String, isDir: Boolean) {
        when (source) {
            is FolderSource.Phone -> throw IOException(context.getString(R.string.exp_not_source_folder))
            is FolderSource.Termux -> termux().createNow(path, isDir)
            is FolderSource.Remote -> try {
                session(source.connectionId).run { client ->
                    if (client.stat(path) != null) {
                        throw IOException(context.getString(R.string.ws_exists, path.substringAfterLast('/')))
                    }
                    if (isDir) client.makeFolder(path) else client.upload(path, ByteArrayInputStream(ByteArray(0)), Transfer.NONE)
                }
            } catch (e: RemoteException) {
                throw IOException(e.failure.message)
            }
        }
    }

    private fun session(connectionId: String): RemoteSession {
        val connection = remoteStore(context).connection(connectionId) ?: throw IOException(context.getString(R.string.exp_connection_deleted))
        return remoteLink(context).session(connection)
    }
}
