package com.whatcode.run

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class QrCodeTest {

    /** The worked example of ISO/IEC 18004's error correction: "HELLO WORLD" at version 1, level M. */
    @Test
    fun errorCorrectionMatchesThePublishedExample() {
        val data = intArrayOf(32, 91, 11, 120, 209, 114, 220, 77, 67, 64, 236, 17, 236, 17, 236, 17)
        assertArrayEquals(intArrayOf(196, 35, 39, 119, 235, 215, 231, 226, 93, 23), QrCode.errorCorrection(data, 10))
    }

    @Test
    fun formatAndVersionBitsMatchTheSpecTables() {
        val formats = listOf(
            "101010000010010", "101000100100101", "101111001111100", "101101101001011",
            "100010111111001", "100000011001110", "100111110010111", "100101010100000",
        )
        formats.forEachIndexed { mask, bits -> assertEquals(bits.toInt(2), QrCode.formatBits(mask)) }
        assertEquals(0x07C94, QrCode.versionBits(7))
        assertEquals(0x085BC, QrCode.versionBits(8))
        assertEquals(0x09A99, QrCode.versionBits(9))
        assertEquals(0x0A4D3, QrCode.versionBits(10))
    }

    @Test
    fun theSizeGrowsWithTheText() {
        assertEquals(21, QrCode.encode("a".repeat(14)).size)
        assertEquals(25, QrCode.encode("a".repeat(15)).size)
        assertEquals(57, QrCode.encode("a".repeat(QrCode.MAX_BYTES)).size)
        assertThrows(IllegalArgumentException::class.java) { QrCode.encode("a".repeat(QrCode.MAX_BYTES + 1)) }
    }

    @Test
    fun theFinderPatternsAreInThreeCorners() {
        val code = QrCode.encode("http://192.168.1.20:40000/")
        for ((left, top) in listOf(0 to 0, code.size - 7 to 0, 0 to code.size - 7)) {
            val drawn = (0 until 7).map { y -> (0 until 7).joinToString("") { x -> if (code[left + x, top + y]) "#" else "." } }
            assertEquals(listOf("#######", "#.....#", "#.###.#", "#.###.#", "#.###.#", "#.....#", "#######"), drawn)
        }
        assertTrue(code[8, code.size - 8])
    }

    @Test
    fun whatIsWrittenCanBeReadBack() {
        for (length in listOf(1, 14, 15, 26, 27, 62, 84, 85, 122, 152, 180, 213)) {
            val text = "http://192.168.1.20:40000/?wc_token=0123456789abcdef".repeat(5).take(length)
            assertEquals(text, read(QrCode.encode(text)))
        }
    }

    /** A plain reader for a clean level M code: the mask from the format bits, the zigzag, the blocks, the bytes. */
    private fun read(code: QrCode.Matrix): String {
        val size = code.size
        val version = (size - 17) / 4
        val format = (0..14).fold(0) { bits, i ->
            val dark = if (i < 8) code[size - 1 - i, 8] else code[8, size - 15 + i]
            bits or ((if (dark) 1 else 0) shl i)
        }
        val mask = (0 until 8).first { QrCode.formatBits(it) == format }
        val align = listOf(
            listOf(), listOf(6, 18), listOf(6, 22), listOf(6, 26), listOf(6, 30), listOf(6, 34),
            listOf(6, 22, 38), listOf(6, 24, 42), listOf(6, 26, 46), listOf(6, 28, 50),
        )[version - 1]
        fun reserved(x: Int, y: Int): Boolean {
            if (x == 6 || y == 6) return true
            if (x < 9 && y < 9 || x >= size - 8 && y < 9 || x < 9 && y >= size - 8) return true
            if (version >= 7 && (x >= size - 11 && y < 6 || y >= size - 11 && x < 6)) return true
            val last = align.lastOrNull()
            return align.any { cx ->
                align.any { cy ->
                    val corner = cx == 6 && cy == 6 || cx == 6 && cy == last || cx == last && cy == 6
                    !corner && x in cx - 2..cx + 2 && y in cy - 2..cy + 2
                }
            }
        }
        val bits = StringBuilder()
        var right = size - 1
        var upward = true
        while (right > 0) {
            if (right == 6) right--
            for (step in 0 until size) {
                val y = if (upward) size - 1 - step else step
                for (x in listOf(right, right - 1)) {
                    if (reserved(x, y)) continue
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
                    bits.append(if (code[x, y] != flip) '1' else '0')
                }
            }
            right -= 2
            upward = !upward
        }
        val words = bits.chunked(8).filter { it.length == 8 }.map { it.toInt(2) }
        val sizes = listOf(
            listOf(16), listOf(28), listOf(44), listOf(32, 32), listOf(43, 43), listOf(27, 27, 27, 27),
            listOf(31, 31, 31, 31), listOf(38, 38, 39, 39), listOf(36, 36, 36, 37, 37), listOf(43, 43, 43, 43, 44),
        )[version - 1]
        val ecc = listOf(10, 16, 26, 18, 24, 16, 18, 22, 22, 26)[version - 1]
        assertEquals(sizes.sum() + ecc * sizes.size, words.size)
        val blocks = sizes.map { mutableListOf<Int>() }
        var at = 0
        for (i in 0 until sizes.max()) sizes.forEachIndexed { b, n -> if (i < n) blocks[b].add(words[at++]) }
        val checks = sizes.map { mutableListOf<Int>() }
        for (i in 0 until ecc) for (check in checks) check.add(words[at++])
        blocks.forEachIndexed { b, block ->
            assertArrayEquals(QrCode.errorCorrection(block.toIntArray(), ecc), checks[b].toIntArray())
        }
        val stream = blocks.flatten().joinToString("") { it.toString(2).padStart(8, '0') }
        assertEquals("0100", stream.take(4))
        val count = if (version < 10) 8 else 16
        val length = stream.substring(4, 4 + count).toInt(2)
        val bytes = ByteArray(length) { stream.substring(4 + count + it * 8, 12 + count + it * 8).toInt(2).toByte() }
        return String(bytes, Charsets.UTF_8)
    }
}
