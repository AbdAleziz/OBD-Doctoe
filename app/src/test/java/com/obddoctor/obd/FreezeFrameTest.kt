package com.obddoctor.obd

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * إطار التجميد (Mode 02): الكود المسبِّب + القيم لحظة العطل، بلا قيمة بلا تحقق.
 *
 * صيغة الرد: 42 <PID> <رقم الإطار> <بيانات>.
 */
class FreezeFrameTest {

    private fun elmFor(fake: FakeElm) = Elm327(fake.input, fake.output, { }, null, 4)

    /** سيارة تحمل إطاراً للكود [dtc] وتعلن دعم الحساسات في [supported]. */
    private fun fakeWithFrame(dtc: String = "0171", supported: List<String>): FakeElm = FakeElm().apply {
        overrides["020200"] = "420200$dtc"
        overrides["020000"] = "420000" + maskHex(supported)
        overrides["020500"] = "420500" + "7B"         // حرارة 83
        overrides["020400"] = "420400" + "80"          // حمل 50.2%
        overrides["020D00"] = "420D00" + "00"          // سرعة 0
        overrides["020C00"] = "420C00" + "0C80"        // 800 rpm
        overrides["020600"] = "420600" + "94"          // +15.6%
        overrides["020700"] = "420700" + "8C"          // +9.4%
    }

    /** قناع دعم للنطاق 01..20: بت لكل PID، بلا علامة «النطاق التالي». */
    private fun maskHex(ids: List<String>): String {
        var mask = 0L
        for (id in ids) mask = mask or (1L shl (32 - id.toInt(16)))
        return String.format("%08X", mask)
    }

    @Test fun reads_triggering_code_and_values_in_diagnostic_order() {
        val fake = fakeWithFrame(supported = listOf("04", "05", "06", "07", "0C", "0D"))
        val frame = runBlocking { elmFor(fake).readFreezeFrameData() }
        assertEquals("P0171", frame.dtc)
        assertFalse(frame.isEmpty)
        // الحرارة والحمل والسرعة أولاً ثم الدورات ثم التعديلات
        assertEquals(
            listOf(Pid.COOLANT, Pid.LOAD, Pid.SPEED, Pid.RPM, Pid.SHORT_TRIM, Pid.LONG_TRIM),
            frame.values.keys.toList(),
        )
        assertEquals(800f, frame.values.getValue(Pid.RPM), 0.001f)
        assertEquals(0f, frame.values.getValue(Pid.SPEED), 0.001f)
    }

    @Test fun fuel_trims_are_decoded_from_the_frame() {
        val fake = fakeWithFrame(supported = listOf("04", "05", "06", "07", "0C", "0D"))
        val frame = runBlocking { elmFor(fake).readFreezeFrameData() }
        // (0x94 - 128) * 100 / 128 = 15.625 ، (0x8C - 128) * 100 / 128 = 9.375
        assertEquals(15.625f, frame.values.getValue(Pid.SHORT_TRIM), 0.001f)
        assertEquals(9.375f, frame.values.getValue(Pid.LONG_TRIM), 0.001f)
    }

    @Test fun only_pids_the_unit_declares_are_requested() {
        val fake = fakeWithFrame(supported = listOf("05", "0C"))
        runBlocking { elmFor(fake).readFreezeFrameData() }
        assertTrue(fake.log.contains("020500"))
        assertTrue(fake.log.contains("020C00"))
        // غير معلن في خريطة الدعم: لا يُطلب (لا تضيع مهلة عليه)
        assertFalse(fake.log.contains("020400"))
        assertFalse(fake.log.contains("020600"))
    }

    @Test fun zero_code_means_no_frame_and_no_further_reads() {
        val fake = fakeWithFrame(dtc = "0000", supported = listOf("04", "05"))
        val frame = runBlocking { elmFor(fake).readFreezeFrameData() }
        assertTrue(frame.isEmpty)
        assertNull(frame.dtc)
        assertFalse(fake.log.contains("020500"))
    }

    @Test fun unsupported_mode_02_gives_an_empty_frame() {
        val frame = runBlocking { elmFor(FakeElm()).readFreezeFrameData() }
        assertTrue(frame.isEmpty)
    }

    @Test fun a_value_from_a_different_frame_number_is_rejected() {
        val fake = fakeWithFrame(supported = listOf("05"))
        fake.overrides["020500"] = "420501" + "7B"      // رقم الإطار 01 لا 00
        val frame = runBlocking { elmFor(fake).readFreezeFrameData() }
        assertNull(frame.values[Pid.COOLANT])
        assertEquals("P0171", frame.dtc)
    }

    @Test fun malformed_code_is_not_trusted() {
        val fake = fakeWithFrame(dtc = "ZZZZ", supported = listOf("05"))
        val frame = runBlocking { elmFor(fake).readFreezeFrameData() }
        assertNull(frame.dtc)
        // الخريطة سليمة فتبقى القيم
        assertEquals(83f, frame.values.getValue(Pid.COOLANT), 0.001f)
    }

    @Test fun code_is_decoded_with_the_right_system_letter() {
        // 0x4300 ⇒ C0300 ، 0x8100 ⇒ B0100
        assertEquals("C0300", decodeDtc("4300"))
        val fake = fakeWithFrame(dtc = "0420", supported = listOf("05"))
        assertEquals("P0420", runBlocking { elmFor(fake).readFreezeFrameData() }.dtc)
    }
}
