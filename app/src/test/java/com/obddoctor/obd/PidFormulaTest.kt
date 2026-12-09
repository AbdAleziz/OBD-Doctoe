package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات معادلات الحساسات الموسّعة (المرحلة الأولى).
 *
 * كل معادلة لها متجه واحد على الأقل معروف من المعيار (SAE J1979)، ف(Value) تُحسب من
 * بايتات خام لا من رقم جاهز، فلا تُختبر الدالة بمخرجاتها نفسها.
 */
class PidFormulaTest {

    private fun dec(p: Pid, vararg bytes: Int): Float? = p.decode(bytes.toList())

    // ------------------------------------------------ الأكسجين واللامدا

    @Test fun `o2 voltage is the byte divided by two hundred`() {
        assertEquals(0.64f, dec(Pid.O2_VOLT_1, 0x80)!!, 0.0001f)
        assertEquals(1.275f, dec(Pid.O2_VOLT_1, 0xFF)!!, 0.0001f)
        assertEquals(0f, dec(Pid.O2_VOLT_1, 0x00)!!, 0.0001f)
    }

    @Test fun `o2 trim follows the standard scale and rejects the not used marker`() {
        // البايت الأول من رد PID 14 هو الجهد، والثاني تعديل الوقود: نمرّر الرد كاملاً
        assertEquals(0f, dec(Pid.O2_TRIM_1, 0x00, 128)!!, 0.0001f)
        assertEquals(-21.875f, dec(Pid.O2_TRIM_1, 0x00, 100)!!, 0.0001f)
        // البايت 0xFF يعني أن الحساس خارج حساب التعديل: لا تُعرض له قيمة
        assertNull("0xFF is a marker, not a reading", dec(Pid.O2_TRIM_1, 0x00, 0xFF))
    }

    @Test fun `wide range equivalence ratio is two over sixty five thousand five hundred and thirty six`() {
        // 0x8000 هي نسبة المكافئ 1.0 (stoichiometric)
        assertEquals(1f, dec(Pid.O2_WIDE_LAMBDA_1, 0x80, 0x00)!!, 0.0001f)
        assertEquals(0f, dec(Pid.O2_WIDE_LAMBDA_1, 0x00, 0x00)!!, 0.0001f)
        assertEquals(0.5f, dec(Pid.EQUIV_RATIO, 0x40, 0x00)!!, 0.0001f)
    }

    @Test fun `wide range voltage lives in the second half of the payload`() {
        assertEquals(4f, dec(Pid.O2_WIDE_VOLT_1, 0x80, 0x00, 0x80, 0x00)!!, 0.0001f)
        assertEquals(0f, dec(Pid.O2_WIDE_VOLT_1, 0x00, 0x00, 0x00, 0x00)!!, 0.0001f)
    }

    @Test fun `wide range current is the last two bytes minus one hundred and twenty eight`() {
        assertEquals(0f, dec(Pid.O2_WIDE2_CURRENT_1, 0x80, 0x00, 0x80, 0x00)!!, 0.0001f)
        assertEquals(-128f, dec(Pid.O2_WIDE2_CURRENT_1, 0x00, 0x00, 0x00, 0x00)!!, 0.0001f)
    }

    @Test fun `the two rows of one pid are cut from the same payload`() {
        val payload = listOf(0x80, 0x00, 0x80, 0x00)
        assertEquals(1f, Pid.O2_WIDE_LAMBDA_1.decode(payload)!!, 0.0001f)
        assertEquals(4f, Pid.O2_WIDE_VOLT_1.decode(payload)!!, 0.0001f)
    }

    @Test fun `the presence mask is the raw byte of the module`() {
        assertEquals(15f, dec(Pid.O2_SENSORS_2BANKS, 0x0F)!!, 0.001f)
        assertEquals(0f, dec(Pid.O2_SENSORS_4BANKS, 0x00)!!, 0.001f)
    }

    // ------------------------------------------------ EGR

    @Test fun `commanded egr is a percentage of the byte`() {
        assertEquals(100f, dec(Pid.EGR_COMMANDED, 0xFF)!!, 0.0001f)
        assertEquals(0f, dec(Pid.EGR_COMMANDED, 0x00)!!, 0.0001f)
    }

    @Test fun `egr error is the trim scale`() {
        assertEquals(0f, dec(Pid.EGR_ERROR, 128)!!, 0.0001f)
        assertEquals(-100f, dec(Pid.EGR_ERROR, 0)!!, 0.0001f)
    }

    // ------------------------------------------------ تعديل الوقود بنك 2

    @Test fun `bank two fuel trim uses the same scale as bank one`() {
        assertEquals(0f, dec(Pid.SHORT_TRIM_B2, 128)!!, 0.0001f)
        assertEquals(-21.875f, dec(Pid.SHORT_TRIM_B2, 100)!!, 0.0001f)
        assertEquals(99.21875f, dec(Pid.SHORT_TRIM_B2, 0xFF)!!, 0.0001f)
        assertEquals(0f, dec(Pid.LONG_TRIM_B2, 128)!!, 0.0001f)
        assertEquals(-21.875f, dec(Pid.LONG_TRIM_B2, 100)!!, 0.0001f)
        // نفس البايت يعطي نفس القيمة في البنكين
        assertEquals(dec(Pid.SHORT_TRIM, 128)!!, dec(Pid.SHORT_TRIM_B2, 128)!!, 0.0001f)
        assertEquals(dec(Pid.LONG_TRIM, 100)!!, dec(Pid.LONG_TRIM_B2, 100)!!, 0.0001f)
    }

    @Test fun `the two bank two trims ask for two different pids`() {
        assertEquals("08", Pid.SHORT_TRIM_B2.id)
        assertEquals("09", Pid.LONG_TRIM_B2.id)
    }

    // ------------------------------------------------ حالة نظام الوقود (PID 03)

    @Test fun `fuel system status is one byte per bank`() {
        // PID 03: البايت الأول للبنك الأول والثاني للبنك الثاني
        val payload = listOf(0x02, 0x01)
        assertEquals(2f, Pid.FUEL_SYSTEM_1.decode(payload)!!, 0.001f)
        assertEquals(1f, Pid.FUEL_SYSTEM_2.decode(payload)!!, 0.001f)
        // والبايت الأول وحده لا يكفي لقراءة بنك 2
        assertNull("bank two needs both bytes", Pid.FUEL_SYSTEM_2.decode(listOf(0x02)))
    }

    @Test fun `the closed loop state is the only one a verdict may rest on`() {
        assertTrue(FuelStatus.isClosedLoop(FuelStatus.CLOSED_LOOP))
        assertFalse(FuelStatus.isClosedLoop(FuelStatus.CLOSED_LOOP_FAULT))
    }

    // ------------------------------------------------ الكتلايزر والعادم

    @Test fun `catalyst temperature is the two bytes over ten minus forty`() {
        assertEquals(397.6f, dec(Pid.CAT_TEMP_B1S1, 0x11, 0x18)!!, 0.001f)
        assertEquals(-40f, dec(Pid.CAT_TEMP_B2S1, 0x00, 0x00)!!, 0.001f)
    }

    @Test fun `exhaust gas temperature sensors are cut one after the other`() {
        val payload = listOf(0x0F, 0x11, 0x18, 0x11, 0x18, 0x11, 0x18, 0x11, 0x18)
        assertEquals(397.6f, Pid.EGT_B1S1.decode(payload)!!, 0.001f)
        assertEquals(397.6f, Pid.EGT_B1S2.decode(payload)!!, 0.001f)
        assertEquals(397.6f, Pid.EGT_B1S3.decode(payload)!!, 0.001f)
        assertEquals(397.6f, Pid.EGT_B1S4.decode(payload)!!, 0.001f)
    }

    // ------------------------------------------------ التيربو والبوست

    @Test fun `boost pressure is read from the fourth and fifth bytes`() {
        // البايتات: D=0x19 E=0x00 تعطي 6400 * 0.03125 = 200 kPa
        val payload = listOf(0x00, 0x00, 0x00, 0x19, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        assertEquals(200f, Pid.BOOST_PRESSURE.decode(payload)!!, 0.01f)
    }

    // ------------------------------------------------ الديزل

    @Test fun `diesel particulate filter temperature skips the support byte`() {
        // البايت A قناع دعم (مثل EGT): الحرارة من B وC. قبل الإصلاح كان A يدخل في الحساب.
        val data = listOf(0x0F, 0x11, 0x18, 0, 0, 0, 0, 0, 0)
        assertEquals(397.6f, Pid.DPF_TEMP.decode(data)!!, 0.001f)
    }

    @Test fun `absolute fuel rail pressure is ten times the two bytes`() {
        assertEquals(2560f, dec(Pid.RAIL_PRESSURE_ABS, 0x01, 0x00)!!, 0.01f)
    }

    @Test fun `injection timing is the two bytes over one hundred and twenty eight minus two hundred and ten`() {
        assertEquals(-209f, dec(Pid.INJECTION_TIMING, 0x00, 0x80)!!, 0.001f)
    }

    // ------------------------------------------------ الخانق والدواسة

    @Test fun `throttle and pedal positions are a percentage of the byte`() {
        assertEquals(50.196f, dec(Pid.THROTTLE_RELATIVE, 128)!!, 0.001f)
        assertEquals(100f, dec(Pid.THROTTLE_ABS_B, 0xFF)!!, 0.001f)
        assertEquals(0f, dec(Pid.PEDAL_D, 0x00)!!, 0.001f)
        assertEquals(100f, dec(Pid.PEDAL_E, 0xFF)!!, 0.001f)
        assertEquals(50.196f, dec(Pid.PEDAL_F, 128)!!, 0.001f)
        assertEquals(50.196f, dec(Pid.PEDAL_RELATIVE, 128)!!, 0.001f)
    }

    // ------------------------------------------------ الوقود والهواء

    @Test fun `absolute load is the two bytes as a percentage`() {
        assertEquals(100f, dec(Pid.LOAD_ABSOLUTE, 0x00, 0xFF)!!, 0.001f)
        assertEquals(0f, dec(Pid.LOAD_ABSOLUTE, 0x00, 0x00)!!, 0.001f)
    }

    @Test fun `barometric pressure is the byte itself`() {
        assertEquals(101f, dec(Pid.BAROMETRIC, 101)!!, 0.001f)
    }

    @Test fun `evaporative purge is a percentage of the byte`() {
        assertEquals(100f, dec(Pid.EVAP_PURGE, 0xFF)!!, 0.001f)
    }

    @Test fun `evaporative vapor pressure is signed and divided by four`() {
        assertEquals(-8192f, dec(Pid.EVAP_VAPOR_PRESSURE, 0x80, 0x00)!!, 0.001f)
        assertEquals(0f, dec(Pid.EVAP_VAPOR_PRESSURE, 0x00, 0x00)!!, 0.001f)
    }

    @Test fun `absolute evaporative pressure is the two bytes over two hundred`() {
        assertEquals(1.28f, dec(Pid.EVAP_ABS_PRESSURE, 0x01, 0x00)!!, 0.001f)
    }

    @Test fun `evaporative pressure is signed`() {
        assertEquals(-1f, dec(Pid.EVAP_PRESSURE, 0xFF, 0xFF)!!, 0.001f)
        assertEquals(1f, dec(Pid.EVAP_PRESSURE, 0x00, 0x01)!!, 0.001f)
    }

    // ------------------------------------------------ رفض القيم التالفة

    @Test fun `a value outside the range is refused instead of shown`() {
        assertNull("rpm above the sane range", dec(Pid.RPM, 0xFF, 0xFF))
    }

    @Test fun `extra bytes do not disturb the first one`() {
        // بايت زائد في الرد لا يغيّر قيمة الصف (يقرأ ما يحتاجه فقط)
        assertEquals(0.64f, dec(Pid.O2_VOLT_1, 0x80, 0x00)!!, 0.0001f)
    }

    @Test fun `a short answer is refused`() {
        assertNull("no bytes at all", Pid.O2_VOLT_1.decode(emptyList()))
        // صفّ التعديل يحتاج بايتين (الجهد ثم التعديل) فلا يكفي بايت واحد
        assertNull("one byte for a two byte pid", Pid.O2_TRIM_1.decode(listOf(0x80)))
    }

    @Test fun `rows without a published formula never produce a number`() {
        assertNull(dec(Pid.EGR_DIESEL, 1, 2, 3, 4, 5, 6, 7))
        assertNull(dec(Pid.DPF_STATUS, 1, 2, 3, 4, 5, 6, 7))
        assertNull(dec(Pid.NOX_SENSOR, 1, 2, 3, 4, 5, 6, 7, 8, 9))
        assertNull(dec(Pid.TURBO_RPM, 1, 2, 3, 4, 5))
        // البوست له صيغة معروفة، فصفر ضغط قراءة شرعية لا رفض
        assertEquals(0f, dec(Pid.BOOST_PRESSURE, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)!!, 0.001f)
    }

    @Test fun `the boost pressure pid is experimental and never used for a verdict`() {
        assertFalse("boost pressure is unverified", Pid.BOOST_PRESSURE.verified)
        assertFalse("an unverified pid is never analysis safe", Pid.BOOST_PRESSURE.analysisSafe)
        // المصدر الأساسي للتيربو هو ضغط المانيفولد (0x0B) وهو موثّق
        assertTrue(Pid.MAP.verified)
        assertTrue(Pid.MAP.analysisSafe)
        assertEquals(Group.TURBO, Pid.MAP.group)
    }

    @Test fun `the manifold pressure is listed in the engine group as well as the turbo one`() {
        // ضغط المانيفولد (0x0B) يظهر في نظام التيربو وفي نظام المحرك معاً،
        // فلا يختفي عن السيارات التي لا تيربو فيها (بنزين طبيعي).
        assertEquals(Group.TURBO, Pid.MAP.group)
        assertTrue(Pid.MAP.inGroup(Group.TURBO))
        assertTrue(Pid.MAP.inGroup(Group.ENGINE))
        // بقية الحساسات تبقى في مجموعة واحدة
        assertTrue(Pid.RPM.inGroup(Group.ENGINE))
        assertFalse(Pid.RPM.inGroup(Group.TURBO))
    }

    @Test fun `only boost pressure and evap pressure pids are experimental so far`() {
        val experimental = Pid.entries.filter { !it.verified }.map { it.id }.toSet()
        assertEquals(setOf("54", "70"), experimental)
    }

    @Test fun `the normal range is only claimed when it is known`() {
        assertEquals(true, Pid.BAROMETRIC.isNormal(101f))
        assertEquals(false, Pid.BAROMETRIC.isNormal(20f))
        assertNull("no known range means no verdict", Pid.O2_VOLT_1.isNormal(0.5f))
    }

    @Test fun rows_sharing_a_pid_id_agree_on_layout_and_never_overlap() {
        Pid.entries.filter { !it.derived }.groupBy { it.id }.forEach { (id, rows) ->
            // كل الصفوف تقطّع رداً واحداً: لا بد أن يتفقوا على طوله
            assertEquals("rows of PID $id disagree on pidBytes: " + rows.map { it.name }, 1, rows.map { it.pidBytes }.toSet().size)
            rows.forEach { r ->
                assertTrue("${r.name} exceeds the reply of PID $id", r.offset + r.bytes <= r.pidBytes)
            }
            // ولا يتداخل صفّان في البايتات نفسها
            val sorted = rows.sortedBy { it.offset }
            for (i in 1 until sorted.size) {
                assertTrue(
                    "${sorted[i - 1].name} and ${sorted[i].name} overlap on PID $id",
                    sorted[i - 1].offset + sorted[i - 1].bytes <= sorted[i].offset,
                )
            }
        }
    }

    @Test fun pid_3f_is_the_catalyst_temperature_of_bank_2_sensor_2() {
        val rows = Pid.entries.filter { it.id == "3F" }
        assertEquals(listOf(Pid.CAT_TEMP_B2S2), rows)
    }
}
