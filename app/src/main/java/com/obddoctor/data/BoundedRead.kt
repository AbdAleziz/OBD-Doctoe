package com.obddoctor.data

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** أقصى حجم لملف نسخة احتياطية مستورد (بايت): الأكبر يُرفض بدل أن يملأ الذاكرة. */
const val MAX_IMPORT_BYTES = 32 * 1024 * 1024

/**
 * يقرأ المجرى نصاً UTF-8 بسقف [maxBytes]؛ يرجع null إن تجاوز الملف السقف.
 * يمنع ملفاً ضخماً (عن قصد أو بالخطأ) من إسقاط التطبيق بنفاد الذاكرة.
 */
fun InputStream.readTextBounded(maxBytes: Int = MAX_IMPORT_BYTES): String? {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var total = 0L
    while (true) {
        val n = read(buf)
        if (n < 0) break
        total += n
        if (total > maxBytes) return null
        out.write(buf, 0, n)
    }
    return out.toString(Charsets.UTF_8.name())
}
