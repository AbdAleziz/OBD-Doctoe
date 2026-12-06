package com.obddoctor.alerts

import com.obddoctor.obd.Level
import com.obddoctor.obd.Pid
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات سياسة إطلاق التنبيهات.
 *
 * الاختبار المحوري: تحذير ثم خطر خلال فترة السماح — يجب أن يُطلق تنبيه الخطر
 * ولا يبتلعه فترة سماح التحذير.
 */
class AlertPolicyTest {

    private val t = 1_000_000L

    @Test fun `the first exceedance alerts`() {
        val p = AlertPolicy()
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.WARN, t))
    }

    @Test fun `the same warning does not repeat while it stays high`() {
        val p = AlertPolicy()
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.WARN, t))
        assertFalse(p.shouldAlert(Pid.COOLANT, Level.WARN, t + 1_000))
    }

    @Test fun `a danger that follows a warning is not swallowed by the grace period`() {
        val p = AlertPolicy()
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.WARN, t))
        // تصاعد إلى خطر بعد عشر ثوانٍ: فترة سماح التحذير لا تبتلعه
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.BAD, t + 10_000))
    }

    @Test fun `a danger that follows a warning one second later also alerts`() {
        val p = AlertPolicy()
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.WARN, t))
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.BAD, t + 1_000))
    }

    @Test fun `a danger straight from normal alerts`() {
        val p = AlertPolicy()
        // قراءة طبيعية: لا تنبيه، لكنها تُسجَّل كآخر مستوى مرصود
        assertFalse(p.shouldAlert(Pid.COOLANT, Level.OK, t))
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.BAD, t + 500))
    }

    @Test fun `the danger does not repeat while it stays high`() {
        val p = AlertPolicy()
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.BAD, t))
        assertFalse(p.shouldAlert(Pid.COOLANT, Level.BAD, t + 1_000))
        assertFalse(p.shouldAlert(Pid.COOLANT, Level.BAD, t + 5_000))
    }

    @Test fun `the danger has its own grace period`() {
        val p = AlertPolicy()
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.BAD, t))
        // تذبذب حول الحد: تحذير ثم خطر، والخطر مُطلق قبل قليل فلا يُعاد
        assertFalse(p.shouldAlert(Pid.COOLANT, Level.WARN, t + 1_000))
        assertFalse(p.shouldAlert(Pid.COOLANT, Level.BAD, t + 2_000))
        // عودة إلى الطبيعي ثم خطر جديد بعد انتهاء فترة السماح
        assertFalse(p.shouldAlert(Pid.COOLANT, Level.OK, t + 3_000))
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.BAD, t + 21_000))
    }

    @Test fun `a new exceedance after the grace period alerts again`() {
        val p = AlertPolicy()
        assertTrue(p.shouldAlert(Pid.OIL_TEMP, Level.WARN, t))
        assertFalse(p.shouldAlert(Pid.OIL_TEMP, Level.OK, t + 100))
        // تجاوز جديد داخل فترة السماح: يُبتلع عمداً
        assertFalse(p.shouldAlert(Pid.OIL_TEMP, Level.WARN, t + 5_000))
        assertFalse(p.shouldAlert(Pid.OIL_TEMP, Level.OK, t + 6_000))
        // تجاوز جديد بعد انتهاء الفترة
        assertTrue(p.shouldAlert(Pid.OIL_TEMP, Level.WARN, t + 21_000))
    }

    @Test fun `sensors do not block each other`() {
        val p = AlertPolicy()
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.WARN, t))
        assertTrue(p.shouldAlert(Pid.OIL_TEMP, Level.BAD, t + 1_000))
    }

    @Test fun `reset forgets the previous alerts`() {
        val p = AlertPolicy()
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.WARN, t))
        p.reset()
        assertTrue(p.shouldAlert(Pid.COOLANT, Level.WARN, t + 1_000))
    }
}
