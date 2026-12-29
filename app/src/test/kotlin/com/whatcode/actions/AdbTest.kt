package com.whatcode.actions

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.math.BigInteger
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

class AdbTest {

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

    /** The expected values come from a separate implementation of BoringSSL's steps. */
    @Test
    fun keyExchangeMatchesTheReference() {
        val client = AdbSpake2(true, "592781".toByteArray(), ByteArray(64) { 1 })
        val server = AdbSpake2(false, "592781".toByteArray(), ByteArray(64) { 2 })
        assertEquals("db80e27e33f52353a9c7a20ffb6b9d10268f148f48bc63a5842f4b268241603e", hex(client.message))
        assertEquals("b8fe25e3fa47f30a7687e8941be46404c8d14314ef8ca2cfe70e8fda582841d9", hex(server.message))
        val key = "67d6c68a19493453eb38fd8e97a7ac77cd0587673324d01cfa897fc117dd1208" +
            "ccdf47b4c93b3cb89fdd21423263e283b3efb74b5363c8ca51bb1703aab707c6"
        assertEquals(key, hex(client.key(server.message)))
        assertEquals(key, hex(server.key(client.message)))
    }

    @Test
    fun pairingCipherCountsEachDirection() {
        val one = AdbPairingCipher(ByteArray(64) { 3 })
        val other = AdbPairingCipher(ByteArray(64) { 3 })
        repeat(2) { assertEquals("hello", String(other.decrypt(one.encrypt("hello".toByteArray())))) }
    }

    @Test
    fun publicKeyHasAndroidsLayout() {
        val modulus = BigInteger.ONE.shiftLeft(2047) + BigInteger.valueOf(12345)
        val buffer = ByteBuffer.wrap(AdbWire.publicKey(modulus, BigInteger.valueOf(65537))).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(524, buffer.capacity())
        assertEquals(64, buffer.getInt(0))
        assertEquals(-1, buffer.getInt(4) * modulus.toInt())
        assertEquals(12345, buffer.getInt(8))
        assertEquals(65537, buffer.getInt(520))
    }

    @Test
    fun messagesAreReadAsWritten() {
        val out = ByteArrayOutputStream()
        AdbWire.write(out, AdbWire.OPEN, 1, 2, "shell:id".toByteArray())
        val message = AdbWire.read(DataInputStream(ByteArrayInputStream(out.toByteArray())))
        assertEquals(AdbWire.OPEN, message.command)
        assertEquals(2, message.arg1)
        assertArrayEquals("shell:id".toByteArray(), message.data)
    }

    @Test
    fun helperRunsOnlyForTheToken() {
        ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")).use { server ->
            thread {
                repeat(2) {
                    server.accept().use { socket ->
                        runCatching { ActionShellServer.serve(socket, "secret", 7) { command -> 0 to command.joinToString(" ") } }
                    }
                }
            }
            val reply = ActionShellServer.call(server.localPort, "secret", listOf("input", "tap"))
            assertEquals(7L, reply.version)
            assertEquals("input tap", reply.output)
            assertThrows(IllegalStateException::class.java) { ActionShellServer.call(server.localPort, "other", listOf("id")) }
        }
    }
}
