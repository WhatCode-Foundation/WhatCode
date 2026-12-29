package com.whatcode.actions

import java.io.DataInputStream
import java.io.OutputStream
import java.math.BigInteger
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** The bytes of adb and of Wireless debugging pairing. No Android here (unit tested). */
object AdbWire {

    const val CNXN = 0x4e584e43
    const val STLS = 0x534c5453
    const val OPEN = 0x4e45504f
    const val OKAY = 0x59414b4f
    const val WRTE = 0x45545257
    const val CLSE = 0x45534c43
    const val VERSION = 0x01000001
    const val TLS_VERSION = 0x01000000
    const val MAX_DATA = 1 shl 20

    const val SPAKE2_MSG = 0
    const val PEER_INFO = 1
    private const val PEER_INFO_SIZE = 8192

    class Message(val command: Int, val arg0: Int, val arg1: Int, val data: ByteArray)

    fun write(out: OutputStream, command: Int, arg0: Int, arg1: Int, data: ByteArray = ByteArray(0)) {
        val buffer = ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(command).putInt(arg0).putInt(arg1).putInt(data.size)
        buffer.putInt(data.sumOf { it.toInt() and 0xff }).putInt(command.inv()).put(data)
        out.write(buffer.array())
        out.flush()
    }

    fun read(input: DataInputStream): Message {
        val header = ByteArray(24).also { input.readFully(it) }
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = buffer.int
        val arg0 = buffer.int
        val arg1 = buffer.int
        val size = buffer.int
        buffer.int
        check(buffer.int == command.inv() && size in 0..MAX_DATA) { "Not an adb message." }
        return Message(command, arg0, arg1, ByteArray(size).also { input.readFully(it) })
    }

    /** A 2048-bit RSA key in the form Android keeps the keys of paired computers in. */
    fun publicKey(modulus: BigInteger, exponent: BigInteger): ByteArray {
        val word = BigInteger.ONE.shiftLeft(32)
        val buffer = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(64)
        buffer.putInt(word.subtract(modulus.mod(word).modInverse(word)).toInt())
        buffer.put(little(modulus, 256))
        buffer.put(little(BigInteger.ONE.shiftLeft(4096).mod(modulus), 256))
        buffer.putInt(exponent.toInt())
        return buffer.array()
    }

    private fun little(value: BigInteger, size: Int): ByteArray {
        val big = value.toByteArray()
        return ByteArray(size) { if (it < big.size) big[big.size - 1 - it] else 0 }
    }

    /** What the phone is told during pairing: the public key and a name for it. */
    fun peerInfo(publicKey: ByteArray, name: String): ByteArray {
        val text = (Base64.getEncoder().encodeToString(publicKey) + " " + name).toByteArray()
        val info = ByteArray(PEER_INFO_SIZE)
        // info[0] is the type, 0 for a public key.
        text.copyInto(info, 1)
        return info
    }

    fun writePairing(out: OutputStream, type: Int, payload: ByteArray) {
        val buffer = ByteBuffer.allocate(6 + payload.size)
        buffer.put(1).put(type.toByte()).putInt(payload.size).put(payload)
        out.write(buffer.array())
        out.flush()
    }

    fun readPairing(input: DataInputStream, type: Int): ByteArray {
        check(input.readByte().toInt() == 1) { "This Android pairs in a way that is not known here." }
        check(input.readByte().toInt() == type) { "Unexpected pairing message." }
        val size = input.readInt()
        check(size in 1..PEER_INFO_SIZE * 2) { "Unexpected pairing message." }
        return ByteArray(size).also { input.readFully(it) }
    }
}

/** Encrypts what follows the key exchange of pairing. Each direction counts its own messages. */
class AdbPairingCipher(keyMaterial: ByteArray) {

    private val key: SecretKeySpec
    private var sent = 0L
    private var received = 0L

    init {
        // HKDF-SHA256 with no salt.
        val secret = hmac(ByteArray(32), keyMaterial)
        val info = "adb pairing_auth aes-128-gcm key".toByteArray()
        key = SecretKeySpec(hmac(secret, info + 1.toByte()).copyOf(16), "AES")
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(key, "HmacSHA256")) }.doFinal(data)

    private fun run(mode: Int, count: Long, data: ByteArray): ByteArray {
        val nonce = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN).putLong(count).array()
        return Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, key, GCMParameterSpec(128, nonce))
            doFinal(data)
        }
    }

    fun encrypt(data: ByteArray): ByteArray = run(Cipher.ENCRYPT_MODE, sent++, data)

    fun decrypt(data: ByteArray): ByteArray = run(Cipher.DECRYPT_MODE, received++, data)
}
