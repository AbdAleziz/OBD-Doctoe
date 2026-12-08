package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات فك خرائط دعم الحساسات (Mode 01 PID 00 / 20 / 40 / 60 / 80 / A0 / C0).
 *
 * المتجهات مأخوذة من المثال المرجعي في المعيار: رد BE1FA813 يعني أن السيارة
 * تعلن دعم 01 و03 و04 و05 و06 و07 و0C و0D و0E و0F و10 و11 و13 و15 و1C و1F.
 */
class PidSupportTest {

    @Test fun `the documented mask example decodes to the documented pids`() {
        val mask = listOf(0xBE, 0x1F, 0xA8, 0x13)
        val ids = PidSupport.parseMask(0x00, mask)
        assertEquals(
            listOf("01", "03", "04", "05", "06", "07", "0C", "0D", "0E", "0F", "10", "11", "13", "15", "1C", "1F"),
            ids,
        )
    }

    @Test fun `the last bit of a range is not a pid but a flag for the next range`() {
        // PID 20 هو خريطة الدعم التالية (21..40)، لا حساس يُطلب
        val ids = PidSupport.parseMask(0x00, listOf(0xBE, 0x1F, 0xA8, 0x13))
        assertFalse("20 is a range map, not a measurement", ids.contains("20"))
    }

    @Test fun `a range map covers the pids of its own range only`() {
        // خريطة 0x20 تغطي PIDs 21..40
        val ids = PidSupport.parseMask(0x20, listOf(0xBE, 0x1F, 0xA8, 0x13))
        assertTrue(ids.contains("21"))
        assertTrue(ids.contains("3F"))
        assertFalse(ids.contains("20"))
        assertFalse(ids.contains("01"))
    }

    @Test fun `the next range flag is the last bit of the mask`() {
        assertTrue(PidSupport.hasNextRange(listOf(0xBE, 0x1F, 0xA8, 0x13)))
        assertFalse(PidSupport.hasNextRange(listOf(0xBE, 0x1F, 0xA8, 0x12)))
    }

    @Test fun `a short or empty answer yields no pids`() {
        assertTrue(PidSupport.parseMask(0x00, listOf(0xBE, 0x1F)).isEmpty())
        assertTrue(PidSupport.parseMask(0x00, emptyList()).isEmpty())
        assertFalse(PidSupport.hasNextRange(listOf(0xBE)))
    }

    @Test fun `the seven standard ranges are the ones the standard defines`() {
        assertEquals(listOf(0x00, 0x20, 0x40, 0x60, 0x80, 0xA0, 0xC0), PidSupport.RANGES.toList())
    }

    @Test fun `oxygen sensor presence decodes into sensor names`() {
        // 0x13: البتات 0..3 بنك 1، 4..7 بنك 2
        assertEquals(
            listOf("B1S2", "B1S4", "B2S2", "B2S4"),
            PidSupport.decodeO2Presence(0b10101010, 2),
        )
        // 0x1D: ثمانية حساسات: حاسان في كل بنك (B1S1, B1S2, B2S1, B2S2, B3S1, B3S2, B4S1, B4S2)
        assertEquals(listOf("B1S1", "B4S2"), PidSupport.decodeO2Presence(0b10000001, 4))
        assertTrue(PidSupport.decodeO2Presence(0, 2).isEmpty())
    }
}
