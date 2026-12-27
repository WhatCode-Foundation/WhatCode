package com.whatcode.run

import kotlin.math.abs

/**
 * A small QR code encoder for the address Share on LAN shows: byte mode, error correction level M, versions 1 to 10
 * (up to 213 bytes). No Android here (unit tested).
 */
object QrCode {

    /** The most bytes that fit. */
    const val MAX_BYTES = 213

    /** Error correction bytes per block, then the data bytes of each block, for versions 1 to 10 at level M. */
    private val ECC = intArrayOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26)
    private val BLOCKS = arrayOf(
        intArrayOf(16), intArrayOf(28), intArrayOf(44), intArrayOf(32, 32), intArrayOf(43, 43),
        intArrayOf(27, 27, 27, 27), intArrayOf(31, 31, 31, 31), intArrayOf(38, 38, 39, 39),
        intArrayOf(36, 36, 36, 37, 37), intArrayOf(43, 43, 43, 43, 44),
    )
    private val ALIGN = arrayOf(
        intArrayOf(), intArrayOf(6, 18), intArrayOf(6, 22), intArrayOf(6, 26), intArrayOf(6, 30), intArrayOf(6, 34),
        intArrayOf(6, 22, 38), intArrayOf(6, 24, 42), intArrayOf(6, 26, 46), intArrayOf(6, 28, 50),
    )

    /** The squares of a code, `true` for black, without the quiet zone around it. */
    class Matrix(val size: Int, private val dark: BooleanArray) {
        operator fun get(x: Int, y: Int): Boolean = dark[y * size + x]
    }

    fun encode(text: String): Matrix {
        val bytes = text.toByteArray(Charsets.UTF_8)
        val version = (1..10).firstOrNull { bytes.size <= capacity(it) }
            ?: throw IllegalArgumentException("Too long for a QR code")
        val words = interleave(dataWords(bytes, version), version)
        val grid = Grid(version * 4 + 17)
        grid.drawPatterns(version)
        grid.drawWords(words)
        var best = 0
        var bestScore = Int.MAX_VALUE
        for (mask in 0 until 8) {
            grid.mask(mask)
            grid.drawFormat(mask)
            val score = grid.penalty()
            if (score < bestScore) {
                best = mask
                bestScore = score
            }
            grid.mask(mask) // the same again takes it off
        }
        grid.mask(best)
        grid.drawFormat(best)
        return Matrix(grid.size, grid.dark)
    }

    private fun capacity(version: Int): Int {
        val header = if (version < 10) 12 else 20
        return (BLOCKS[version - 1].sum() * 8 - header) / 8
    }

    private fun dataWords(bytes: ByteArray, version: Int): IntArray {
        val total = BLOCKS[version - 1].sum()
        val bits = ArrayList<Boolean>(total * 8)
        fun put(value: Int, count: Int) {
            for (i in count - 1 downTo 0) bits.add((value ushr i) and 1 == 1)
        }
        put(0b0100, 4)
        put(bytes.size, if (version < 10) 8 else 16)
        for (b in bytes) put(b.toInt() and 0xFF, 8)
        put(0, minOf(4, total * 8 - bits.size))
        while (bits.size % 8 != 0) bits.add(false)
        var pad = 0xEC
        while (bits.size < total * 8) {
            put(pad, 8)
            pad = pad xor (0xEC xor 0x11)
        }
        return IntArray(total) { i -> (0 until 8).fold(0) { v, b -> (v shl 1) or (if (bits[i * 8 + b]) 1 else 0) } }
    }

    private fun interleave(data: IntArray, version: Int): IntArray {
        val sizes = BLOCKS[version - 1]
        val ecc = ECC[version - 1]
        var at = 0
        val blocks = sizes.map { n -> data.copyOfRange(at, at + n).also { at += n } }
        val checks = blocks.map { errorCorrection(it, ecc) }
        val out = ArrayList<Int>()
        for (i in 0 until sizes.max()) for (block in blocks) if (i < block.size) out.add(block[i])
        for (i in 0 until ecc) for (check in checks) out.add(check[i])
        return out.toIntArray()
    }

    /** Reed-Solomon over GF(256) with the polynomial 0x11D. */
    internal fun errorCorrection(data: IntArray, count: Int): IntArray {
        val divisor = IntArray(count)
        divisor[count - 1] = 1
        var root = 1
        repeat(count) {
            for (j in 0 until count) {
                divisor[j] = multiply(divisor[j], root)
                if (j + 1 < count) divisor[j] = divisor[j] xor divisor[j + 1]
            }
            root = multiply(root, 2)
        }
        val rest = IntArray(count)
        for (b in data) {
            val factor = b xor rest[0]
            rest.copyInto(rest, 0, 1, count)
            rest[count - 1] = 0
            for (i in 0 until count) rest[i] = rest[i] xor multiply(divisor[i], factor)
        }
        return rest
    }

    private fun multiply(a: Int, b: Int): Int {
        var z = 0
        for (i in 7 downTo 0) {
            z = (z shl 1) xor ((z ushr 7) * 0x11D)
            z = z xor (((b ushr i) and 1) * a)
        }
        return z
    }

    /** The 15 format bits for level M and [mask]. */
    internal fun formatBits(mask: Int): Int {
        var rest = mask
        repeat(10) { rest = (rest shl 1) xor ((rest ushr 9) * 0x537) }
        return ((mask shl 10) or rest) xor 0x5412
    }

    /** The 18 version bits that versions 7 and up carry. */
    internal fun versionBits(version: Int): Int {
        var rest = version
        repeat(12) { rest = (rest shl 1) xor ((rest ushr 11) * 0x1F25) }
        return (version shl 12) or rest
    }

    private class Grid(val size: Int) {
        val dark = BooleanArray(size * size)
        private val fixed = BooleanArray(size * size)

        private fun set(x: Int, y: Int, black: Boolean) {
            dark[y * size + x] = black
            fixed[y * size + x] = true
        }

        private fun bit(value: Int, i: Int) = (value ushr i) and 1 == 1

        fun drawPatterns(version: Int) {
            for (i in 0 until size) {
                set(6, i, i % 2 == 0)
                set(i, 6, i % 2 == 0)
            }
            for ((cx, cy) in listOf(3 to 3, size - 4 to 3, 3 to size - 4)) {
                for (dy in -4..4) for (dx in -4..4) {
                    val x = cx + dx
                    val y = cy + dy
                    val ring = maxOf(abs(dx), abs(dy))
                    if (x in 0 until size && y in 0 until size) set(x, y, ring != 2 && ring != 4)
                }
            }
            val places = ALIGN[version - 1]
            val last = places.lastIndex
            for (i in places.indices) for (j in places.indices) {
                if (i == 0 && j == 0 || i == 0 && j == last || i == last && j == 0) continue
                for (dy in -2..2) for (dx in -2..2) set(places[i] + dx, places[j] + dy, maxOf(abs(dx), abs(dy)) != 1)
            }
            drawFormat(0) // keeps the squares free until the mask is chosen
            if (version >= 7) {
                val bits = versionBits(version)
                for (i in 0 until 18) {
                    val a = size - 11 + i % 3
                    val b = i / 3
                    set(a, b, bit(bits, i))
                    set(b, a, bit(bits, i))
                }
            }
        }

        fun drawFormat(mask: Int) {
            val bits = formatBits(mask)
            for (i in 0..5) set(8, i, bit(bits, i))
            set(8, 7, bit(bits, 6))
            set(8, 8, bit(bits, 7))
            set(7, 8, bit(bits, 8))
            for (i in 9..14) set(14 - i, 8, bit(bits, i))
            for (i in 0..7) set(size - 1 - i, 8, bit(bits, i))
            for (i in 8..14) set(8, size - 15 + i, bit(bits, i))
            set(8, size - 8, true)
        }

        fun drawWords(words: IntArray) {
            var i = 0
            var right = size - 1
            while (right >= 1) {
                if (right == 6) right = 5
                val upward = (right + 1) and 2 == 0
                for (step in 0 until size) {
                    val y = if (upward) size - 1 - step else step
                    for (x in intArrayOf(right, right - 1)) {
                        if (fixed[y * size + x] || i >= words.size * 8) continue
                        dark[y * size + x] = bit(words[i ushr 3], 7 - (i and 7))
                        i++
                    }
                }
                right -= 2
            }
        }

        fun mask(mask: Int) {
            for (y in 0 until size) for (x in 0 until size) {
                if (fixed[y * size + x]) continue
                val flip = when (mask) {
                    0 -> (x + y) % 2 == 0
                    1 -> y % 2 == 0
                    2 -> x % 3 == 0
                    3 -> (x + y) % 3 == 0
                    4 -> (x / 3 + y / 2) % 2 == 0
                    5 -> x * y % 2 + x * y % 3 == 0
                    6 -> (x * y % 2 + x * y % 3) % 2 == 0
                    else -> ((x + y) % 2 + x * y % 3) % 2 == 0
                }
                if (flip) dark[y * size + x] = !dark[y * size + x]
            }
        }

        /** How hard the picture is to read; the mask with the lowest number is used. */
        fun penalty(): Int {
            var score = 0
            val lines = (0 until size).map { y -> String(CharArray(size) { if (dark[y * size + it]) '1' else '0' }) } +
                (0 until size).map { x -> String(CharArray(size) { if (dark[it * size + x]) '1' else '0' }) }
            for (line in lines) {
                var run = 1
                for (i in 1..line.length) {
                    if (i < line.length && line[i] == line[i - 1]) {
                        run++
                    } else {
                        if (run >= 5) score += run - 2
                        run = 1
                    }
                }
                for (i in 0..line.length - 11) {
                    if (line.startsWith("10111010000", i) || line.startsWith("00001011101", i)) score += 40
                }
            }
            for (y in 0 until size - 1) for (x in 0 until size - 1) {
                val c = dark[y * size + x]
                if (c == dark[y * size + x + 1] && c == dark[(y + 1) * size + x] && c == dark[(y + 1) * size + x + 1]) score += 3
            }
            val total = size * size
            val black = dark.count { it }
            score += ((abs(black * 20 - total * 10) + total - 1) / total - 1) * 10
            return score
        }
    }
}
