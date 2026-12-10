package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** اختبارات حدود التنبيه المخصّصة للمستخدم. */
class ThresholdsTest {

    @Test fun `the coolant limit follows the chosen thresholds`() {
        val t = Thresholds(coolantWarn = 100f, coolantBad = 110f)
        assertEquals(Level.OK, levelOf(Pid.COOLANT, 95f, t))
        assertEquals(Level.WARN, levelOf(Pid.COOLANT, 105f, t))
        assertEquals(Level.BAD, levelOf(Pid.COOLANT, 115f, t))
    }

    @Test fun `a missing reading is always normal`() {
        assertEquals(Level.OK, levelOf(Pid.COOLANT, null, Thresholds()))
    }

    @Test fun `voltage limits work on both sides`() {
        val t = Thresholds(voltsLowBad = 11.5f, voltsLowWarn = 12f, voltsHighWarn = 14.9f, voltsHighBad = 15.5f)
        assertEquals(Level.BAD, levelOf(Pid.VOLTS, 10f, t))
        assertEquals(Level.WARN, levelOf(Pid.VOLTS, 11.8f, t))
        assertEquals(Level.OK, levelOf(Pid.VOLTS, 13.8f, t))
        assertEquals(Level.WARN, levelOf(Pid.VOLTS, 15.2f, t))
        assertEquals(Level.BAD, levelOf(Pid.VOLTS, 16f, t))
    }

    @Test fun `a 24V system is judged by half its voltage`() {
        val t = Thresholds()
        assertEquals(Level.OK, levelOf(Pid.VOLTS, 27.5f, t))
        assertEquals(Level.WARN, levelOf(Pid.VOLTS, 30f, t))
        assertEquals(Level.BAD, levelOf(Pid.VOLTS, 31.5f, t))
        assertEquals(Level.BAD, levelOf(Pid.VOLTS, 21f, t))
        // نظام 12V بشاحن معطوب يبقى خطراً: 18V لا تُفسَّر على أنها 24V
        assertEquals(Level.BAD, levelOf(Pid.VOLTS, 18f, t))
    }

    @Test fun `the default thresholds keep the old behaviour`() {
        assertEquals(Level.WARN, levelOf(Pid.COOLANT, 108f))
        assertEquals(Level.BAD, levelOf(Pid.COOLANT, 120f))
        assertEquals(Level.WARN, levelOf(Pid.RPM, 6000f))
        assertEquals(Level.BAD, levelOf(Pid.RPM, 7000f))
    }

    @Test fun `thresholds survive a save and load`() {
        val t = Thresholds(coolantWarn = 101f, coolantBad = 112f, rpmWarn = 5000f)
        val back = Thresholds.decode(Thresholds.encode(t))
        assertNotNull(back)
        assertEquals(t, back)
    }

    @Test fun `a damaged thresholds text is rejected instead of guessed`() {
        assertNull(Thresholds.decode(null))
        assertNull(Thresholds.decode(""))
        assertNull(Thresholds.decode("1,2,3"))
    }
}
