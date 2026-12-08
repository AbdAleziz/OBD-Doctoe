package com.obddoctor.obd

import androidx.annotation.StringRes
import com.obddoctor.R

/**
 * حالة نظام الوقود كما تردها وحدة التحكم في PID 03 (Fuel System Status).
 *
 * PID 03 يرجع بايتين: الأول للبنك الأول والثاني للبنك الثاني، وكل بايت يحمل رمز حالة:
 *
 *  - 0  المحرك متوقف.
 *  - 1  دائرة مفتوحة: حرارة المحرك غير كافية بعد.
 *  - 2  دائرة مغلقة: تعديل الوقود محسوب من حساس الأكسجين، وهي الحالة الوحيدة
 *     التي يُبنى عليها حكم على تعديل الوقود.
 *  - 4  دائرة مفتوحة: حمل المحرك أو قطع وقود أثناء التباطؤ.
 *  - 8  دائرة مفتوحة: خلل في نظام الوقود.
 *  - 16 دائرة مغلقة لكن في خلل في التغذية الراجعة من حساس الأكسجين.
 *
 * أي رمز غير ذلك رد غير صالح، فلا يُعرض كأنه حالة معروفة.
 *
 * القيم من جدول «Fuel System Status» في معيار SAE J1979.
 */
object FuelStatus {

    /** المحرك متوقف. */
    const val OFF = 0

    /** دائرة مفتوحة: المحرك لم يدخل حرارة التشغيل بعد. */
    const val OPEN_COLD = 1

    /** دائرة مغلقة: التعديل محسوب من حساس الأكسجين. */
    const val CLOSED_LOOP = 2

    /** دائرة مفتوحة: حمل المحرك أو قطع وقود أثناء التباطؤ. */
    const val OPEN_LOAD = 4

    /** دائرة مفتوحة: خلل في نظام الوقود. */
    const val OPEN_FAILURE = 8

    /** دائرة مغلقة مع خلل في التغذية الراجعة. */
    const val CLOSED_LOOP_FAULT = 16

    /** وصف نصي للحالة (من الموارد ليتبع لغة التطبيق). */
    @StringRes
    fun labelRes(code: Int): Int = when (code) {
        OFF -> R.string.fuel_status_off
        OPEN_COLD -> R.string.fuel_status_open_cold
        CLOSED_LOOP -> R.string.fuel_status_closed
        OPEN_LOAD -> R.string.fuel_status_open_load
        OPEN_FAILURE -> R.string.fuel_status_open_fault
        CLOSED_LOOP_FAULT -> R.string.fuel_status_closed_fault
        else -> R.string.fuel_status_unknown
    }

    /**
     * هل النظام مغلق على حساس الأكسجين بلا خلل؟
     *
     * الحالة 16 (مغلق مع خلل في التغذية الراجعة) ليست دائرة مغلقة سليمة،
     * فلا يُبنى عليها حكم على تعديل الوقود.
     */
    fun isClosedLoop(code: Int): Boolean = code == CLOSED_LOOP

    /** هل الرمز معروف أصلاً في جدول المعيار؟ */
    fun isKnown(code: Int): Boolean = when (code) {
        OFF, OPEN_COLD, CLOSED_LOOP, OPEN_LOAD, OPEN_FAILURE, CLOSED_LOOP_FAULT -> true
        else -> false
    }
}
