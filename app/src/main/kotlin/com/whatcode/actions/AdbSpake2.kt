package com.whatcode.actions

import java.math.BigInteger
import java.security.MessageDigest

/**
 * The password-authenticated key exchange of Wireless debugging pairing: SPAKE2 over edwards25519, the way BoringSSL's
 * spake25519 does it (adb uses that one). No Android here (unit tested).
 *
 * Not constant time. Each key exchange uses a new random number and a code that Android shows once.
 */
class AdbSpake2(private val client: Boolean, password: ByteArray, random: ByteArray) {

    private val hash = sha512(password)
    private val secret = number(random).mod(L).shiftLeft(3)
    private val scalar: BigInteger

    /** What the other side is sent. */
    val message: ByteArray

    init {
        // BoringSSL adds multiples of the group order until the three low bits are zero.
        var w = number(hash).mod(L)
        var order = L
        for (bit in 0..2) {
            if (w.testBit(bit)) w = w.add(order)
            order = order.shiftLeft(1)
        }
        scalar = w
        message = encode(add(multiply(secret, BASE), multiply(scalar, if (client) M else N)))
    }

    /** The shared key (64 bytes), from the other side's [message]. */
    fun key(theirs: ByteArray): ByteArray {
        require(theirs.size == 32) { "Wrong pairing message." }
        val point = decode(theirs) ?: throw IllegalArgumentException("Wrong pairing message.")
        val mask = multiply(scalar, if (client) N else M)
        val shared = encode(multiply(secret, add(point, negate(mask))))
        val sha = MessageDigest.getInstance("SHA-512")
        val ordered = if (client) listOf(CLIENT, SERVER, message, theirs) else listOf(CLIENT, SERVER, theirs, message)
        for (part in ordered + listOf(shared, hash)) {
            sha.update(ByteArray(8) { (part.size.toLong() shr (8 * it)).toByte() })
            sha.update(part)
        }
        return sha.digest()
    }

    /** Extended coordinates. */
    private class Point(val x: BigInteger, val y: BigInteger, val z: BigInteger, val t: BigInteger)

    private companion object {
        val CLIENT = "adb pair client\u0000".toByteArray()
        val SERVER = "adb pair server\u0000".toByteArray()

        val TWO: BigInteger = BigInteger.valueOf(2)
        val P: BigInteger = TWO.pow(255) - BigInteger.valueOf(19)
        val L: BigInteger = TWO.pow(252) + BigInteger("27742317777372353535851937790883648493")
        val D: BigInteger = (BigInteger.valueOf(-121665) * BigInteger.valueOf(121666).modInverse(P)).mod(P)
        val ROOT_OF_MINUS_ONE: BigInteger = TWO.modPow((P - BigInteger.ONE).shiftRight(2), P)

        val BASE = fixed("5866666666666666666666666666666666666666666666666666666666666666")
        val M = fixed("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e")
        val N = fixed("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778")

        fun fixed(hex: String) = decode(ByteArray(32) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() })!!

        fun sha512(data: ByteArray): ByteArray = MessageDigest.getInstance("SHA-512").digest(data)

        /** Little endian. */
        fun number(bytes: ByteArray) = BigInteger(1, bytes.reversedArray())

        fun decode(bytes: ByteArray): Point? {
            val value = number(bytes)
            val y = value.clearBit(255).mod(P)
            val yy = y * y
            val xx = ((yy - BigInteger.ONE) * (D * yy + BigInteger.ONE).modInverse(P)).mod(P)
            var x = xx.modPow((P + BigInteger.valueOf(3)).shiftRight(3), P)
            if ((x * x).mod(P) != xx) x = (x * ROOT_OF_MINUS_ONE).mod(P)
            if ((x * x).mod(P) != xx) return null
            if (x.testBit(0) != value.testBit(255)) x = (P - x).mod(P)
            return Point(x, y, BigInteger.ONE, (x * y).mod(P))
        }

        fun encode(point: Point): ByteArray {
            val inverse = point.z.modInverse(P)
            val x = (point.x * inverse).mod(P)
            var value = (point.y * inverse).mod(P)
            if (x.testBit(0)) value = value.setBit(255)
            val big = value.toByteArray()
            return ByteArray(32) { if (it < big.size) big[big.size - 1 - it] else 0 }
        }

        fun add(a: Point, b: Point): Point {
            val first = (a.y - a.x) * (b.y - b.x)
            val second = (a.y + a.x) * (b.y + b.x)
            val c = TWO * D * a.t * b.t
            val d = TWO * a.z * b.z
            val e = second - first
            val f = d - c
            val g = d + c
            val h = second + first
            return Point((e * f).mod(P), (g * h).mod(P), (f * g).mod(P), (e * h).mod(P))
        }

        fun negate(a: Point) = Point((P - a.x).mod(P), a.y, a.z, (P - a.t).mod(P))

        fun multiply(by: BigInteger, point: Point): Point {
            var result = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
            for (bit in by.bitLength() - 1 downTo 0) {
                result = add(result, result)
                if (by.testBit(bit)) result = add(result, point)
            }
            return result
        }
    }
}
