package com.obddoctor.obd

import java.util.Locale

/**
 * رسالة خطأ بلغة الواجهة الحالية (MainActivity تضبط Locale الافتراضي من اختيار المستخدم).
 *
 * رسائل الاستثناءات في طبقة الاتصال تصل للمستخدم كما هي في حالة «فشل الاتصال»،
 * فلا يجوز أن تبقى بالعربية وحدها حين تكون الواجهة إنجليزية.
 */
internal fun localized(ar: String, en: String): String =
    if (Locale.getDefault().language.equals("en", ignoreCase = true)) en else ar
