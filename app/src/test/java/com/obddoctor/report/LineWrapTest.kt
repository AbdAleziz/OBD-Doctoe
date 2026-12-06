package com.obddoctor.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * اختبارات لفّ أسطر تقرير PDF.
 *
 * العطل الذي أصلحناه: عنوان الكود الطويل وأسطر التفاصيل كانت تُرسم في سطر واحد
 * فيخرج عن الصفحة. القاعدة الآن: لا سطر يتجاوز عرض الصفحة، ولا يُفقد أي نص.
 */
class LineWrapTest {

    /** عرض صفحة A4 ناقص الهوامش (595 - 2×42) بالنقاط. */
    private val pageWidth = 511f

    /** قياس وهمي: كل حرف عشرة بكسل (أقرب قياس للخط الفعلي بلا أندرويد). */
    private val measure: (String) -> Float = { s -> s.length * 10f }

    @Test fun `short line stays on one line`() {
        assertEquals(
            listOf("P0420 - Catalyst"),
            breakIntoLines("P0420 - Catalyst", pageWidth, measure),
        )
    }

    @Test fun `long code title is split into several lines`() {
        val title = "P0420 - Catalyst System Efficiency Below Threshold Bank 1"
        val lines = breakIntoLines(title, pageWidth, measure)
        assertTrue("العنوان الطويل يجب أن يُلفّ على أكثر من سطر", lines.size > 1)
        // لا يُفقد أي نص: الأسطر ملتصقة بالمسافات تعطي النص الأصلي
        assertEquals(title, lines.joinToString(" "))
    }

    @Test fun `no line exceeds the page width`() {
        val text = "P0128 - Coolant Thermostat Below Regulating Temperature (Bank 1) " +
            "المحرك بارد: افحصثرموسـتات المبرد - Engine coolant below regulating temperature"
        val lines = breakIntoLines(text, pageWidth, measure)
        lines.forEach { line ->
            assertTrue("سطر أعرض من الصفحة: $line", measure(line) <= pageWidth)
        }
        assertEquals(text, lines.joinToString(" "))
    }

    @Test fun `a word wider than the line is cut by character`() {
        // الكلمة أعرض من عرض السطر (10 أحرف × 10 = 100 نقطة > 45)
        assertEquals(
            listOf("ABCD", "EFGH", "IJ"),
            breakIntoLines("ABCDEFGHIJ", 45f, measure),
        )
    }

    @Test fun `explicit line breaks are kept`() {
        assertEquals(listOf("a", "b"), breakIntoLines("a\nb", pageWidth, measure))
        assertEquals(listOf("a", "", "b"), breakIntoLines("a\n\nb", pageWidth, measure))
    }

    @Test fun `empty text gives no lines`() {
        assertTrue(breakIntoLines("", pageWidth, measure).isEmpty())
    }

    @Test fun `long detail line is wrapped not cut`() {
        val detail = "الشركة: تويوتا - الموديل: كامري 2.5 GLE - المحرك: 2.5L 4cyl - بلد الصنع: اليابان"
        val lines = breakIntoLines(detail, pageWidth, measure)
        assertTrue("سطر التفاصيل الطويل يجب أن يُلفّ", lines.size > 1)
        lines.forEach { line ->
            assertTrue("سطر أعرض من الصفحة: $line", measure(line) <= pageWidth)
        }
        assertEquals(detail, lines.joinToString(" "))
    }
}
