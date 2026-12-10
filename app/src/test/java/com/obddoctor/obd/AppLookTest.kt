package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLookTest {

    @Test
    fun `الأشكال الثلاثة بالترتيب المطلوب`() {
        assertEquals(listOf(AppLook.GLASS, AppLook.COCKPIT, AppLook.SUNSET), AppLook.entries.toList())
    }

    @Test
    fun `الترميز والفك يتطابقان لكل شكل`() {
        AppLook.entries.forEach { assertEquals(it, AppLook.decode(it.code)) }
    }

    @Test
    fun `قيمة غير محفوظة أو مجهولة تعني لم يُختر بعد`() {
        assertNull(AppLook.decode(null))
        assertNull(AppLook.decode(""))
        assertNull(AppLook.decode("neon"))
    }

    @Test
    fun `البلاطات الأربع لكل شكل`() {
        assertTrue(AppLook.GLASS.keyPids.isEmpty())
        assertEquals(
            listOf(Pid.COOLANT, Pid.VOLTS, Pid.INTAKE_TEMP, Pid.LOAD),
            AppLook.COCKPIT.keyPids,
        )
        assertEquals(
            listOf(Pid.SPEED, Pid.COOLANT, Pid.VOLTS, Pid.LOAD),
            AppLook.SUNSET.keyPids,
        )
    }
}
