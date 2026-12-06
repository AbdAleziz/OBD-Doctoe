package com.obddoctor.ui

import com.obddoctor.obd.Pid
import com.obddoctor.obd.UnitPrefs
import com.obddoctor.obd.Units

/**
 * تنسيق القراءات حسب تفضيلات الوحدات.
 *
 * كل القيم تُخزَّن بوحدتها الأصلية (SI) وتُحوَّل هنا وقت العرض فقط،
 * فتغيير الوحدة لا يمسّ دقة الحسابات ولا الملفّات المحفوظة.
 */

/** يحوّل قيمة خام إلى وحدة العرض المختارة. */
fun displayValue(p: Pid, v: Float?, prefs: UnitPrefs): Float? =
    v?.let { Units.convert(it, p.dimension, prefs) }

/** وحدة العرض للحساس: km/h أو mph، °C أو °F، kPa أو psi، L/100km أو mpg... */
fun displayUnit(p: Pid, prefs: UnitPrefs): String =
    Units.unit(p.dimension, prefs, p.unit)

/**
 * عدد الخانات العشرية لعرض قيمة حدّ: يتبع حجم الخطوة.
 * خطوة 0.1 تُعرض بمنزلة عشرية ("12.0 V") بدل "12 V" الذي يبتلع تغيير الضغطة،
 * فلا يبدو للمستخدم أن الأزرار تعمل.
 */
fun stepDecimals(step: Float): Int = when {
    step >= 1f -> 0
    step >= 0.1f -> 1
    else -> 2
}

/**
 * تقريب قيمة حدّ إلى شبكة الخطوة (0.1 أو 1 أو 100...)، فلا تتراكم أخطاء
 * الفاصلة العائمة (12.0 + 0.1 = 12.100001) ولا تنزلق القيمة عن شبكتها.
 */
fun snapToStep(value: Float, step: Float): Float =
    if (step <= 0f) value else (kotlin.math.round(value / step) * step)
