package com.obddoctor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BoundedReadTest {
    @Test fun small_input_is_read_fully_with_arabic() {
        val text = "نسخة احتياطية {\"a\":1}"
        assertEquals(text, text.byteInputStream(Charsets.UTF_8).readTextBounded(1024))
    }

    @Test fun input_over_the_cap_is_rejected() {
        assertNull(ByteArray(2049) { 'x'.code.toByte() }.inputStream().readTextBounded(2048))
    }

    @Test fun input_exactly_at_the_cap_is_accepted() {
        assertEquals(2048, ByteArray(2048) { 'x'.code.toByte() }.inputStream().readTextBounded(2048)?.length)
    }
}
