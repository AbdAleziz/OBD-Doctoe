package com.obddoctor.obd

/**
 * تطبيع النص العربي قبل البحث: إزالة التشكيل والتطويل، وتوحيد صور الألف والياء والتاء المربوطة.
 *
 * السبب: الميكانيكي يكتب «اوكسجين» أو «أوكسجين» أو «أوكسجين» بالحركات، والبحث الحرفي يفشل.
 * التطبيع يجعل هذه الصور الثلاث نتيجة واحدة.
 */
fun normalizeAr(s: String): String {
    if (s.isEmpty()) return s
    val sb = StringBuilder(s.length)
    for (ch in s) {
        when (ch) {
            'أ', 'إ', 'آ', 'ٱ' -> sb.append('ا')
            'ى' -> sb.append('ي')
            'ة' -> sb.append('ه')
            'ؤ' -> sb.append('و')
            'ئ' -> sb.append('ي')
            in '\u064B'..'\u0652' -> Unit
            '\u0640' -> Unit
            '\u0670' -> Unit
            else -> sb.append(ch)
        }
    }
    return sb.toString()
}
