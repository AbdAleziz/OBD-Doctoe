package com.obddoctor.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** اختبارات حساب أعمدة جدول المستند وارتفاعات صفوفه (JVM صرفة). */
class DocTableLayoutTest {

    /** قياس تقريبي: كل حرف 5 نقاط. */
    private val measure = { s: String -> s.length * 5f }

    @Test fun every_column_stays_inside_the_margins_in_both_directions() {
        val rtl = DocTableLayout.columnBounds(true)
        val ltr = DocTableLayout.columnBounds(false)
        assertEquals(DocTableLayout.widths.size, rtl.size)
        assertEquals(DocTableLayout.widths.size, ltr.size)
        // يمين: أول عمود (الوصف) عند جهة البداية
        assertEquals(PAGE_W - PAGE_MARGIN, rtl[0], 0.01f)
        assertTrue(rtl.last() - DocTableLayout.widths.last() >= PAGE_MARGIN - 0.01f)
        // يسار: أول عمود (الوصف) عند جهة البداية
        assertEquals(PAGE_MARGIN + DocTableLayout.widths[0], ltr[0], 0.01f)
        assertTrue(ltr.last() <= PAGE_W - PAGE_MARGIN + 0.01f)
    }

    @Test fun the_columns_do_not_overlap() {
        val rtl = DocTableLayout.columnBounds(true)
        for (i in 1 until rtl.size) {
            val previousLeft = rtl[i - 1] - DocTableLayout.widths[i - 1]
            assertTrue(rtl[i] <= previousLeft)
        }
    }

    @Test fun a_row_is_as_tall_as_its_longest_cell() {
        val short = "قصير"
        val long = "وصف طويل جداً يتجاوز عرض العمود فيُلفّ على أسطر كثيرة"
        val cells = listOf(
            long to DocTableLayout.widths[0],
            short to DocTableLayout.widths[1],
        )
        val height = DocTableLayout.rowHeight(cells, 10.5f, measure)
        val lines = DocTableLayout.lineCount(long, DocTableLayout.widths[0], measure)
        assertTrue(lines > 1)
        assertTrue(height >= lines * (10.5f + 3f))
    }

    @Test fun an_empty_row_still_has_one_line() {
        val cells = listOf("" to DocTableLayout.widths[0], "" to DocTableLayout.widths[1])
        val height = DocTableLayout.rowHeight(cells, 10.5f, measure)
        assertEquals(1 * (10.5f + 3f) + DocTableLayout.ROW_PAD, height, 0.01f)
    }

    @Test fun the_header_height_is_smaller_than_a_full_row() {
        assertTrue(
            DocTableLayout.headerHeight(10.5f) <= DocTableLayout.rowHeight(
                listOf("وصف" to DocTableLayout.widths[0]),
                10.5f,
                measure,
            ),
        )
    }
}
