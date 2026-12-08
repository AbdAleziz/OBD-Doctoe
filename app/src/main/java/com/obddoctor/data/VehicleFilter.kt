package com.obddoctor.data

import com.obddoctor.obd.normalizeAr

/** مفتاح «كل المراحل» في تصفية قائمة السيارات. */
const val FILTER_ALL = "all"

/**
 * هل تطابق السيارة البحث والمرحلة المختارة؟
 *
 * البحث في اسم السيارة واسم الزبون ورقم الهيكل (مع تطبيع العربية: أ/ا، ة/ه، التشكيل)،
 * وفي هاتف الزبون بالأرقام فقط (3 أرقام فأكثر) فيجد «770» داخل «+9647701234567»،
 * وفي رقم اللوحة بصيغة مدمجة (بلا مسافات ولا شرطات وبأرقام لاتينية) فيجد «12345»
 * داخل «بغداد 12 345 أ» و«١٢٣٤٥» داخل «12345».
 * [status] هو [FILTER_ALL] أو مفتاح [JobStatus].
 */
fun VehicleProfile.matches(query: String, status: String): Boolean {
    if (status != FILTER_ALL && jobStatus.key != status) return false
    val q = normalizeAr(query.trim().lowercase())
    if (q.isEmpty()) return true
    if (listOf(display, customerName, vin).any { normalizeAr(it.lowercase()).contains(q) }) return true
    val digits = Fields.phone(q).removePrefix("+")
    if (digits.length >= 3 && customerPhone.contains(digits)) return true
    val compact = compactPlate(q)
    return compact.isNotEmpty() && compactPlate(plate).contains(compact)
}

/**
 * صيغة مدمجة للوحة أو لنص بحث عنها: أحرف وأرقام فقط، الأرقام لاتينية، العربية مطبَّعة، بلا حالة أحرف.
 *
 * اللوحة تُخزَّن كما كتبها الفني (مسافات، شرطات، أرقام هندية)، فالمقارنة الحرفية تفوّت
 * «12345» داخل «12 345». دالة خالصة بلا أندرويد.
 */
fun compactPlate(s: String): String {
    val out = StringBuilder(s.length)
    for (c in normalizeAr(s.lowercase())) {
        if (Character.isDigit(c)) {
            out.append(('0'.code + Character.digit(c, 10)).toChar())
        } else if (Character.isLetter(c)) {
            out.append(c)
        }
    }
    return out.toString()
}
