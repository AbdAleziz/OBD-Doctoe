package com.obddoctor.obd

import com.obddoctor.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات جدول حالة نظام الوقود (Mode 01 PID 03).
 *
 * القيم من جدول «Fuel System Status» في معيار SAE J1979: بايت لكل بنك.
 */
class FuelStatusTest {

    @Test fun `every standard code is recognised and has its own description`() {
        val codes = listOf(
            FuelStatus.OFF,
            FuelStatus.OPEN_COLD,
            FuelStatus.CLOSED_LOOP,
            FuelStatus.OPEN_LOAD,
            FuelStatus.OPEN_FAILURE,
            FuelStatus.CLOSED_LOOP_FAULT,
        )
        codes.forEach { assertTrue("code $it must be known", FuelStatus.isKnown(it)) }
        // لكل حالة وصف مختلف، فلا يختلط وصفان
        val labels = codes.map { FuelStatus.labelRes(it) }.toSet()
        assertEquals(codes.size, labels.size)
    }

    @Test fun `only a clean closed loop may carry a fuel trim verdict`() {
        assertTrue(FuelStatus.isClosedLoop(FuelStatus.CLOSED_LOOP))
        // مغلقة مع خلل في التغذية الراجعة: ليست دائرة مغلقة سليمة
        assertFalse(FuelStatus.isClosedLoop(FuelStatus.CLOSED_LOOP_FAULT))
        assertFalse(FuelStatus.isClosedLoop(FuelStatus.OPEN_COLD))
        assertFalse(FuelStatus.isClosedLoop(FuelStatus.OPEN_LOAD))
        assertFalse(FuelStatus.isClosedLoop(FuelStatus.OPEN_FAILURE))
        assertFalse(FuelStatus.isClosedLoop(FuelStatus.OFF))
    }

    @Test fun `an unknown code is reported as unknown instead of being guessed`() {
        assertFalse(FuelStatus.isKnown(3))
        assertFalse(FuelStatus.isKnown(255))
        assertEquals(R.string.fuel_status_unknown, FuelStatus.labelRes(3))
        assertEquals(R.string.fuel_status_unknown, FuelStatus.labelRes(255))
    }

    @Test fun `the closed loop code is not confused with the faulty closed loop one`() {
        assertNotEquals(FuelStatus.labelRes(FuelStatus.CLOSED_LOOP), FuelStatus.labelRes(FuelStatus.CLOSED_LOOP_FAULT))
    }
}
