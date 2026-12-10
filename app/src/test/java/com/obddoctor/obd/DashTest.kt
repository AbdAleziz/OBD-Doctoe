package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** اختبارات مدى عدّادات شاشة الحالة. */
class DashTest {

    @Test fun `the rail pressure gauge follows the reading instead of pegging`() {
        // 40,000 kPa (400 بار) تختار الدرجة التي يتجاوز 90% منها القراءة: 50,000 kPa
        val r = DashLayout.liveRange(Pid.RAIL_PRESSURE, 40_000f)!!
        assertEquals(0f, r.first, 0.001f)
        assertEquals(50_000f, r.second, 0.001f)
        val frac = (40_000f - r.first) / (r.second - r.first)
        assertEquals(0.8f, frac, 0.001f)
    }

    @Test fun `the voltage gauge widens for a 24V system`() {
        assertEquals(8f to 16f, DashLayout.liveRange(Pid.VOLTS, 14f))
        assertEquals(16f to 32f, DashLayout.liveRange(Pid.VOLTS, 27.5f))
    }

    @Test fun `a small rail pressure keeps the gauge readable`() {
        // 1,000 kPa: الدرجة 50 بار تكفي فلا يكاد القوس يُرى
        val r = DashLayout.liveRange(Pid.RAIL_PRESSURE, 1_000f)!!
        assertEquals(5_000f, r.second, 0.001f)
        assertEquals(0.2f, (1_000f - r.first) / (r.second - r.first), 0.001f)
    }

    @Test fun `a bigger rail pressure picks a bigger step`() {
        assertEquals(100_000f, DashLayout.liveRange(Pid.RAIL_PRESSURE, 90_000f)!!.second, 0.001f)
        assertEquals(250_000f, DashLayout.liveRange(Pid.RAIL_PRESSURE, 200_000f)!!.second, 0.001f)
    }

    @Test fun `the gauge never reaches full scale`() {
        // لا تتشبّع القراءة عند حدّ الدرجة: 50,000 بالضبط تنتقل إلى الدرجة التالية
        val exact = DashLayout.liveRange(Pid.RAIL_PRESSURE, 50_000f)!!
        assertEquals(100_000f, exact.second, 0.001f)
        assertEquals(0.5f, (50_000f - exact.first) / (exact.second - exact.first), 0.001f)
        // وعموماً: التعبئة ممتلئة ولا تبلغ حدّها في المدى العملي
        var v = 1_000f
        while (v <= 225_000f) {
            val r = DashLayout.liveRange(Pid.RAIL_PRESSURE, v)!!
            val frac = (v - r.first) / (r.second - r.first)
            assertTrue("reading $v gave $frac", frac > 0.15f && frac <= 0.9001f)
            v += 250f
        }
    }

    @Test fun `the rail pressure gauge never pegs above the spec maximum`() {
        // فوق أكبر درجة (2500 بار) يُترك حدّ المواصفة: 655,350 kPa
        val r = DashLayout.liveRange(Pid.RAIL_PRESSURE, 300_000f)!!
        assertEquals(Pid.RAIL_PRESSURE.max, r.second, 0.001f)
        val frac = (300_000f - r.first) / (r.second - r.first)
        assertTrue(frac < 1f)
    }

    @Test fun `a missing reading keeps the static range`() {
        assertEquals(250_000f, DashLayout.liveRange(Pid.RAIL_PRESSURE, null)!!.second, 0.001f)
    }

    @Test fun `the imperial display keeps the same fill`() {
        val prefs = UnitPrefs(pressure = UnitSet.IMPERIAL)
        val metric = DashLayout.liveRange(Pid.RAIL_PRESSURE, 40_000f)!!
        val imperial = DashLayout.liveRange(Pid.RAIL_PRESSURE, 40_000f, prefs)!!
        val mFrac = (40_000f - metric.first) / (metric.second - metric.first)
        val iFrac = (40_000f / Units.KPA_PER_PSI - imperial.first) / (imperial.second - imperial.first)
        assertEquals(mFrac, iFrac, 0.001f)
    }

    @Test fun `the vacuum rail pressure covers its real values`() {
        val r = DashLayout.gaugeRange(Pid.RAIL_PRESSURE_VAC)!!
        assertEquals(5_200f, r.second, 0.001f)
        // 2,000 kPa ضغط بوست: داخل المدى لا خارجَه
        assertTrue(2_000f < r.second)
    }

    @Test fun `a cumulative sensor never becomes a gauge`() {
        assertEquals(null, DashLayout.gaugeRange(Pid.RUNTIME))
        assertEquals(null, DashLayout.gaugeRange(Pid.FUEL_USED))
    }
}
