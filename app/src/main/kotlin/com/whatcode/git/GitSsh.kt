package com.whatcode.git

import com.jcraft.jsch.ChannelExec
import com.jcraft.jsch.HostKey
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import com.jcraft.jsch.Session
import com.jcraft.jsch.UserInfo
import com.whatcode.remote.Credentials
import com.whatcode.remote.SshConnector
import org.eclipse.jgit.errors.TransportException
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RemoteSession
import org.eclipse.jgit.transport.SshSessionFactory
import org.eclipse.jgit.transport.URIish
import org.eclipse.jgit.util.FS
import java.io.InputStream
import java.io.OutputStream

/**
 * SSH for the git that runs in the app, with a key saved in WhatCode. [key] is the key picked for git, or null when
 * none is. A server is trusted the first time it is seen and refused if it shows another identity later; [trusted]
 * and [trust] keep those identities. No Android here (unit tested).
 */
class GitSsh(
    private val key: () -> Credentials?,
    private val trusted: (String) -> String?,
    private val trust: (String, String) -> Unit,
) : SshSessionFactory() {

    override fun getType(): String = "whatcode"

    override fun getSession(uri: URIish, credentialsProvider: CredentialsProvider?, fs: FS?, tms: Int): RemoteSession {
        // Runs the set-up that lets JSch use Ed25519 keys on every phone.
        SshConnector.toString()
        val login = key()
        val secret = login?.privateKey
            ?: throw TransportException(uri, "No SSH key is picked for git. Pick or make one in Settings > Tools > Git.")
        val host = uri.host
        val port = if (uri.port > 0) uri.port else 22
        try {
            val jsch = JSch()
            jsch.hostKeyRepository = FirstUse(jsch)
            jsch.addIdentity("git", secret.copyOf(), null, login.passphrase?.toByteArray(Charsets.UTF_8))
            val session = jsch.getSession(uri.user ?: "git", host, port)
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "publickey")
            session.connect(if (tms > 0) tms else CONNECT_TIMEOUT_MS)
            return Remote(session)
        } catch (e: Exception) {
            val words = e.message.orEmpty()
            throw TransportException(
                uri,
                when {
                    "changed" in words.lowercase() ->
                        "The identity of $host is not the one saved. If you know why it changed, forget saved servers in Settings > Tools > Git."
                    "auth" in words.lowercase() -> "$host refused the SSH key. Add its public key to your account there."
                    else -> "Could not connect to $host: $words"
                },
                e,
            )
        }
    }

    private class Remote(private val session: Session) : RemoteSession {
        override fun exec(commandName: String, timeout: Int): Process {
            val channel = session.openChannel("exec") as ChannelExec
            channel.setCommand(commandName)
            val process = ExecProcess(channel)
            channel.connect(if (timeout > 0) timeout * 1000 else CONNECT_TIMEOUT_MS)
            return process
        }

        override fun disconnect() = session.disconnect()
    }

    /** A command on the server, in the shape git expects. The streams are taken before the channel is connected. */
    private class ExecProcess(private val channel: ChannelExec) : Process() {
        private val output: OutputStream = channel.outputStream
        private val input: InputStream = channel.inputStream
        private val errors: InputStream = channel.errStream

        override fun getOutputStream(): OutputStream = output
        override fun getInputStream(): InputStream = input
        override fun getErrorStream(): InputStream = errors

        override fun waitFor(): Int {
            while (!channel.isClosed) Thread.sleep(20)
            return channel.exitStatus
        }

        override fun exitValue(): Int {
            if (!channel.isClosed) throw IllegalThreadStateException()
            return channel.exitStatus
        }

        override fun destroy() = channel.disconnect()
    }

    private inner class FirstUse(private val jsch: JSch) : HostKeyRepository {
        override fun check(host: String, key: ByteArray): Int {
            val shown = HostKey(host, key)
            val print = "${shown.type} ${shown.getFingerPrint(jsch)}"
            return when (trusted(host)) {
                null -> {
                    trust(host, print)
                    HostKeyRepository.OK
                }
                print -> HostKeyRepository.OK
                else -> HostKeyRepository.CHANGED
            }
        }

        override fun add(hostkey: HostKey, ui: UserInfo?) {}
        override fun remove(host: String?, type: String?) {}
        override fun remove(host: String?, type: String?, key: ByteArray?) {}
        override fun getKnownHostsRepositoryID(): String = "whatcode-git"
        override fun getHostKey(): Array<HostKey> = emptyArray()
        override fun getHostKey(host: String?, type: String?): Array<HostKey> = emptyArray()
    }

    private companion object {
        const val CONNECT_TIMEOUT_MS = 20_000
    }
}
