package com.whatcode.run

import org.junit.Assert.assertEquals
import org.junit.Test

class HttpShownTest {
    private fun result(type: String, body: ByteArray) = HttpResult(200, "OK", listOf("Content-Type" to type), body, false, 5)

    @Test
    fun jsonIsLaidOutAndBinaryIsNotShown() {
        assertEquals("{\n  \"a\": 1\n}", HttpShown.body(result("application/json", "{\"a\":1}".toByteArray())).text)
        assertEquals("Binary data, not shown", HttpShown.body(result("image/png", byteArrayOf(1, 0, 2))).text)
        assertEquals("200 OK \u00B7 5 ms \u00B7 3 B", HttpShown.summary(result("x", ByteArray(3))))
    }
}
