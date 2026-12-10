package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RpmGaugeTest {

    @Test
    fun `الأنماط الثلاثة بالترتيب المطلوب`() {
        assertEquals(
            listOf(RpmGaugeStyle.CLASSIC, RpmGaugeStyle.DEFAULT, RpmGaugeStyle.NEW),
            RpmGaugeStyle.entries.toList(),
        )
    }

    @Test
    fun `التبديل يدور على الأنماط كلها ويعود للبداية`() {
        var s = RpmGaugeStyle.CLASSIC
        val seen = mutableListOf<RpmGaugeStyle>()
        repeat(3) { seen += s; s = s.next() }
        assertEquals(RpmGaugeStyle.entries.toList(), seen)
        assertEquals(RpmGaugeStyle.CLASSIC, s)
    }

    @Test
    fun `الترميز والفك يتطابقان لكل نمط`() {
        RpmGaugeStyle.entries.forEach { assertEquals(it, RpmGaugeStyle.decode(it.code)) }
    }

    @Test
    fun `قيمة محفوظة مجهولة أو فارغة ترجع للافتراضي`() {
        assertEquals(RpmGaugeStyle.DEFAULT, RpmGaugeStyle.decode(null))
        assertEquals(RpmGaugeStyle.DEFAULT, RpmGaugeStyle.decode(""))
        assertEquals(RpmGaugeStyle.DEFAULT, RpmGaugeStyle.decode("neon"))
    }

    @Test
    fun `النسبة محصورة ومقاومة للقيم الفاسدة`() {
        assertEquals(0f, RpmGaugeMath.fraction(null), 0f)
        assertEquals(0f, RpmGaugeMath.fraction(Float.NaN), 0f)
        assertEquals(0f, RpmGaugeMath.fraction(-300f), 0f)
        assertEquals(1f, RpmGaugeMath.fraction(99999f), 0f)
        assertEquals(0.5f, RpmGaugeMath.fraction(4000f), 0.0001f)
        assertEquals(0f, RpmGaugeMath.fraction(2000f, max = 0f), 0f)
    }

    @Test
    fun `القطع المضاءة عند 2150 دورة من 48 قطعة هي 13`() {
        assertEquals(13, RpmGaugeMath.litSegments(2150f, 48))
        assertEquals(0, RpmGaugeMath.litSegments(null, 48))
        assertEquals(48, RpmGaugeMath.litSegments(20000f, 48))
    }

    @Test
    fun `مناطق الدورات`() {
        assertEquals(RpmZone.NORMAL, RpmGaugeMath.zone(null))
        assertEquals(RpmZone.NORMAL, RpmGaugeMath.zone(2150f))
        assertEquals(RpmZone.NORMAL, RpmGaugeMath.zone(5499f))
        assertEquals(RpmZone.HIGH, RpmGaugeMath.zone(5500f))
        assertEquals(RpmZone.HIGH, RpmGaugeMath.zone(6499f))
        assertEquals(RpmZone.REDLINE, RpmGaugeMath.zone(6500f))
        assertEquals(RpmZone.REDLINE, RpmGaugeMath.zone(9000f))
    }

    @Test
    fun `الزوايا تبدأ من 150 وتنتهي عند 390`() {
        assertEquals(150f, RpmGaugeMath.angleAt(0f), 0.001f)
        assertEquals(270f, RpmGaugeMath.angleAt(0.5f), 0.001f)
        assertEquals(390f, RpmGaugeMath.angleAt(1f), 0.001f)
        assertEquals(390f, RpmGaugeMath.angleAt(5f), 0.001f)
        assertTrue(RpmGaugeMath.angleAt(-1f) == 150f)
    }

    @Test
    fun `نص الدورات`() {
        assertEquals("--", RpmGaugeMath.label(null))
        assertEquals("--", RpmGaugeMath.label(Float.NaN))
        assertEquals("2150", RpmGaugeMath.label(2150.4f))
        assertEquals("0", RpmGaugeMath.label(0f))
    }
}
