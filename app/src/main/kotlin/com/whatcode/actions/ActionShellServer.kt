package com.whatcode.actions

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/** Runs one command for the helper or for Shizuku's service. */
object ActionCommand {

    private const val TIMEOUT = 30L
    private const val MAX_CHARS = 200_000

    /** The exit code and the output. */
    fun run(command: Array<String>): Pair<Int, String> {
        val builder = ProcessBuilder(*command).redirectErrorStream(true)
        builder.environment().keys.removeAll(setOf("CLASSPATH", "WHATCODE_PORT", "WHATCODE_TOKEN", "WHATCODE_VERSION"))
        val process = builder.start()
        val watchdog = thread {
            if (!runCatching { process.waitFor(TIMEOUT, TimeUnit.SECONDS) }.getOrDefault(true)) process.destroyForcibly()
        }
        val output = StringBuilder()
        process.inputStream.bufferedReader().use { reader ->
            val buffer = CharArray(8_192)
            while (true) {
                val size = reader.read(buffer)
                if (size < 0) break
                // Read to the end, but keep only what fits through to the app.
                if (output.length < MAX_CHARS) output.append(buffer, 0, minOf(size, MAX_CHARS - output.length))
            }
        }
        val code = process.waitFor()
        watchdog.interrupt()
        return code to output.toString()
    }
}

/**
 * The helper that the app starts over Wireless debugging. It has the rights of adb and goes on until the phone restarts,
 * or until the app is updated or removed. It listens on the phone only, and both sides prove that they know a random
 * token, without sending it, before anything runs: other apps can reach the port, and could take it over.
 *
 * No Android here (unit tested).
 */
object ActionShellServer {

    class Reply(val version: Long, val code: Int, val output: String)

    @JvmStatic
    fun main(args: Array<String>) {
        val port = System.getenv("WHATCODE_PORT")?.toIntOrNull() ?: return
        val token = System.getenv("WHATCODE_TOKEN") ?: return
        val version = System.getenv("WHATCODE_VERSION")?.toLongOrNull() ?: return
        // The app's own package file. It goes away with an update or an uninstall.
        val apk = File(System.getenv("CLASSPATH") ?: return)
        val server = ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 60_000
        while (apk.exists()) {
            val socket = try {
                server.accept()
            } catch (_: SocketTimeoutException) {
                continue
            }
            thread {
                socket.use { if (runCatching { serve(it, token, version, ActionCommand::run) }.getOrNull() == false) exitProcess(0) }
            }
        }
        exitProcess(0)
    }

    private fun proof(token: String, side: String, vararg parts: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(token.toByteArray(), "HmacSHA256"))
        mac.update(side.toByteArray())
        parts.forEach { mac.update(it) }
        return mac.doFinal()
    }

    private fun nonce() = ByteArray(32).also { SecureRandom().nextBytes(it) }

    private fun DataInputStream.bytes(size: Int): ByteArray {
        check(size in 0..1_000_000)
        return ByteArray(size).also { readFully(it) }
    }

    private fun bytes(value: Long) = ByteArray(8) { (value shr (8 * it)).toByte() }

    /** One request. False when the helper was asked to stop. */
    fun serve(socket: Socket, token: String, version: Long, run: (Array<String>) -> Pair<Int, String>): Boolean {
        socket.soTimeout = 10_000
        val input = DataInputStream(socket.getInputStream())
        val output = DataOutputStream(socket.getOutputStream())
        val theirs = input.bytes(32)
        val own = nonce()
        output.writeLong(version)
        output.write(own)
        output.write(proof(token, "server", theirs, own, bytes(version)))
        output.flush()
        check(MessageDigest.isEqual(input.bytes(32), proof(token, "client", own, theirs)))
        val count = input.readInt()
        check(count in 0..1_000)
        val command = Array(count) { String(input.bytes(input.readInt())) }
        val (code, text) = if (count == 0) 0 to "" else runCatching { run(command) }.getOrElse { 1 to it.message.orEmpty() }
        val answer = text.toByteArray()
        output.writeInt(code)
        output.writeInt(answer.size)
        output.write(answer)
        output.flush()
        return count != 0
    }

    /** Asks the helper on [port] to run [command]; an empty one asks it to stop. Throws if it is not the helper. */
    fun call(port: Int, token: String, command: List<String>): Reply = Socket().use { socket ->
        socket.connect(InetSocketAddress("127.0.0.1", port), 2_000)
        socket.soTimeout = 40_000
        val input = DataInputStream(socket.getInputStream())
        val output = DataOutputStream(socket.getOutputStream())
        val own = nonce()
        output.write(own)
        output.flush()
        val version = input.readLong()
        val theirs = input.bytes(32)
        check(MessageDigest.isEqual(input.bytes(32), proof(token, "server", own, theirs, bytes(version)))) {
            "Something else is listening on the helper's port."
        }
        output.write(proof(token, "client", theirs, own))
        output.writeInt(command.size)
        for (part in command) {
            val data = part.toByteArray()
            output.writeInt(data.size)
            output.write(data)
        }
        output.flush()
        val code = input.readInt()
        val size = input.readInt()
        check(size in 0..2_000_000)
        Reply(version, code, String(ByteArray(size).also { input.readFully(it) }))
    }
}
