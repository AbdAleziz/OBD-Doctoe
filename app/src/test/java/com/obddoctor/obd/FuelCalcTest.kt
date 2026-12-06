package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** اختبارات حساب استهلاك الوقود من MAF والسرعة ومن معدل الضخ. */
class FuelCalcTest {

    @Test fun `mass flow of ten grams per second gives about 3 point 29 liters per hour`() {
        val lph = FuelCalc.litersPerHour(10f, diesel = false)
        assertNotNull(lph)
        assertEquals(3.287f, lph!!, 0.01f)
    }

    @Test fun `consumption per 100 km follows speed and mass flow`() {
        // نفس تدفق الهواء عند سرعة أعلى = استهلاك لكل 100 كم أقل
        val slow = FuelCalc.litersPer100km(10f, 50f, diesel = false)
        val fast = FuelCalc.litersPer100km(10f, 100f, diesel = false)
        assertNotNull(slow)
        assertNotNull(fast)
        assertEquals(6.574f, slow!!, 0.02f)
        assertEquals(3.287f, fast!!, 0.02f)
    }

    @Test fun `diesel uses its own air fuel ratio and density`() {
        val petrol = FuelCalc.litersPerHour(10f, diesel = false)
        val diesel = FuelCalc.litersPerHour(10f, diesel = true)
        assertNotNull(petrol)
        assertNotNull(diesel)
        // كثافة الديزل أعلى فالحجم المتدفق أقل
        assertEquals(true, diesel!! < petrol!!)
    }

    @Test fun `a standing car gives no consumption figure`() {
        assertNull(FuelCalc.litersPer100km(10f, 0f, diesel = false))
        assertNull(FuelCalc.litersPer100km(10f, 3f, diesel = false))
    }

    @Test fun `broken readings are rejected instead of guessed`() {
        assertNull(FuelCalc.litersPerHour(0f, diesel = false))
        assertNull(FuelCalc.litersPerHour(-5f, diesel = false))
        assertNull(FuelCalc.litersPerHour(Float.NaN, diesel = false))
    }

    @Test fun `an impossible consumption is rejected`() {
        // 200 لتر لكل ساعة عند 50 كم/ساعة = 400 لتر لكل 100 كم: مستحيل
        assertNull(FuelCalc.litersPer100kmFromRate(200f, 50f))
    }

    @Test fun `the fuel rate of pid 5e is a valid fallback`() {
        val l100 = FuelCalc.litersPer100kmFromRate(3.5f, 50f)
        assertNotNull(l100)
        assertEquals(7f, l100!!, 0.01f)
    }

    @Test fun `mpg round trip keeps the value`() {
        val mpg = FuelCalc.mpg(8f)
        assertNotNull(mpg)
        assertEquals(8f, FuelCalc.l100kmFromMpg(mpg!!)!!, 0.01f)
    }
}
