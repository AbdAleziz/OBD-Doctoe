package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات جدول أنواع الوقود (PID 51) حسب معيار SAE J1979.
 *
 * الخلط بين هجين البنزين (17) والديزل يجعل الاستهلاك يُحسب بثوابت خاطئة.
 */
class FuelTypeTest {

    @Test fun `diesel is recognised by its own codes`() {
        assertTrue(FuelType.isDiesel(4))   // ديزل
        assertTrue(FuelType.isDiesel(19))  // هجين ديزل
        assertTrue(FuelType.isDiesel(23))  // وقود مزدوج يعمل بالديزل
    }

    @Test fun `a gasoline hybrid is not diesel`() {
        assertFalse(FuelType.isDiesel(17)) // هجين بنزين
        assertFalse(FuelType.isDiesel(13)) // وقود مزدوج يعمل بالغاز المضغوط
        assertFalse(FuelType.isDiesel(1))  // بنزين
        assertFalse(FuelType.isDiesel(8))  // كهربائية
        assertFalse(FuelType.isDiesel(0))  // غير متوفر
    }

    @Test fun `the names follow the standard table`() {
        assertEquals("بنزين", FuelType.name(1))
        assertEquals("ديزل", FuelType.name(4))
        assertEquals("هجين - بنزين", FuelType.name(17))
        assertEquals("هجين - ديزل", FuelType.name(19))
        assertEquals("وقود مزدوج - ديزل", FuelType.name(23))
    }

    @Test fun `the sensor list shares the same table`() {
        assertEquals(FuelType.NAMES, Pid.FUEL_TYPE_NAMES)
    }

    @Test fun `a gasoline hybrid is computed with gasoline constants`() {
        val hybrid = FuelType.isDiesel(17)
        val petrol = FuelCalc.litersPerHour(10f, diesel = false)
        assertEquals(petrol, FuelCalc.litersPerHour(10f, diesel = hybrid))
    }

    @Test fun `a diesel is computed with diesel constants`() {
        val diesel = FuelType.isDiesel(4)
        assertTrue(FuelCalc.litersPerHour(10f, diesel = diesel)!! <
            FuelCalc.litersPerHour(10f, diesel = false)!!)
    }
}
