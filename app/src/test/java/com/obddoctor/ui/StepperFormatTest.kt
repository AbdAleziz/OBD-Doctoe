package com.obddoctor.ui

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** اختبارات عرض خطوات تعديل الحدود: كل ضغطة زرّ يجب أن تكون مرئية. */
class StepperFormatTest {

    private fun shown(value: Float, unit: String, step: Float): String =
        String.format(Locale.US, "%.${stepDecimals(step)}f %s", value, unit)

    @Test fun `a tenth of a volt is shown with one decimal`() {
        assertEquals(1, stepDecimals(0.1f))
        assertEquals("12.0 V", shown(12.0f, "V", 0.1f))
        assertEquals("12.1 V", shown(12.1f, "V", 0.1f))
        assertEquals("11.9 V", shown(11.9f, "V", 0.1f))
    }

    @Test fun `one press of the voltage step is visible`() {
        // القيمة القديمة كانت تُعرض "12 V" فلا يُرى إلا بعد خمس ضغطات
        val before = shown(12.0f, "V", 0.1f)
        val after = shown(snapToStep(12.0f + 0.1f, 0.1f), "V", 0.1f)
        assertEquals("12.0 V", before)
        assertEquals("12.1 V", after)
    }

    @Test fun `whole steps stay without decimals`() {
        assertEquals(0, stepDecimals(1f))
        assertEquals(0, stepDecimals(100f))
        assertEquals("105 °C", shown(105f, "°C", 1f))
        assertEquals("5500 rpm", shown(5500f, "rpm", 100f))
    }

    @Test fun `values snap to the step grid`() {
        assertEquals(12.1f, snapToStep(12.0f + 0.1f, 0.1f), 0.0001f)
        assertEquals(11.9f, snapToStep(12.0f - 0.1f, 0.1f), 0.0001f)
        assertEquals(5600f, snapToStep(5500f + 100f, 100f), 0.0001f)
        // القيم التي لا تنتمي للشبكة تُقرّب لأقرب درجة
        assertEquals(12.1f, snapToStep(12.14f, 0.1f), 0.0001f)
    }
}
