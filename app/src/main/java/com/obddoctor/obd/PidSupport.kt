package com.obddoctor.obd

import java.util.Locale

/**
 * فك خرائط دعم الحساسات (Mode 01 PID 00 / 20 / 40 / 60 / 80 / A0 / C0).
 *
 * كل خريطة أربعة بايتات تُقرأ من الأهم إلى الأقل: البت الأول (31) يخصّ PID القاعدة+1،
 * والبت الأخير (0) ليس حساساً بل يقول «النطاق التالي مدعوم» فيُقرأ لنعرف متى نتوقف.
 *
 * كل ما هنا دوال نقية بلا أندرويد، فتُختبر على JVM مباشرة.
 */
object PidSupport {

    /** نطاقات خرائط الدعم القياسية في Mode 01. */
    val RANGES: IntArray = intArrayOf(0x00, 0x20, 0x40, 0x60, 0x80, 0xA0, 0xC0)

    /**
     * يفك خريطة دعم واحدة (4 بايتات) إلى معرّفات الـ PIDs التي تعلنها.
     *
     * [base] هو PID الخريطة نفسها: 0x00 تعني PIDs 01..20، و0x20 تعني 21..40، وهكذا.
     * البت الأخير من كل نطاق (PID منتهٍ بـ 0x20) ليس حساساً بل علامة «النطاق التالي مدعوم»،
     * فيُستثنى من القائمة حتى لا يُطلب من السيارة PID غير موجود.
     */
    fun parseMask(base: Int, bytes: List<Int>): List<String> {
        if (bytes.size < 4) return emptyList()
        val mask = (bytes[0].toLong() shl 24) or (bytes[1].toLong() shl 16) or
            (bytes[2].toLong() shl 8) or bytes[3].toLong()
        return parseMask(base, mask)
    }

    /** نفسها لكن من القناع مباشرة (64 بت، البت 31 = PID القاعدة+1). */
    fun parseMask(base: Int, mask: Long): List<String> {
        val out = ArrayList<String>(32)
        for (i in 0 until 32) {
            if ((mask and (1L shl (31 - i))) == 0L) continue
            val pid = base + i + 1
            // آخر بت في كل نطاق يعني «النطاق التالي مدعوم» وليس حساساً
            if (pid % 0x20 == 0) continue
            out += String.format(Locale.US, "%02X", pid)
        }
        return out
    }

    /** هل تقول الخريطة إن النطاق التالي مدعوم؟ (هو البت الأخير من القناع). */
    fun hasNextRange(bytes: List<Int>): Boolean {
        if (bytes.size < 4) return false
        return (bytes[3].toLong() and 1L) != 0L
    }

    /**
     * يفك قناع وجود حساسات الأكسجين إلى أسماء الحساسات الموجودة.
     *
     * 0x13: البتات 0..3 بنك 1 (الحساسات 1..4) والبِتات 4..7 بنك 2.
     * 0x1D: ثمانية حساسات: بنكان في كل بنك (B1S1, B1S2, B2S1, B2S2, B3S1, B3S2, B4S1, B4S2).
     */
    fun decodeO2Presence(mask: Int, banks: Int): List<String> {
        val names = if (banks == 2) {
            listOf("B1S1", "B1S2", "B1S3", "B1S4", "B2S1", "B2S2", "B2S3", "B2S4")
        } else {
            listOf("B1S1", "B1S2", "B2S1", "B2S2", "B3S1", "B3S2", "B4S1", "B4S2")
        }
        val out = ArrayList<String>(8)
        for (i in names.indices) {
            if ((mask shr i) and 1 == 1) out += names[i]
        }
        return out
    }
}
