package com.obddoctor.obd

import kotlin.math.roundToInt

/**
 * تصاميم عداد الدورات في شاشة الحالة. يُحفظ [code] في الإعدادات،
 * وأي قيمة مجهولة (إصدار أقدم أو ملف تالف) ترجع للتصميم الافتراضي بدل أن تُسقط الشاشة.
 */
enum class RpmGaugeStyle(val code: String) {
    CLASSIC("classic"),
    DEFAULT("default"),
    NEW("new");

    /** التصميم التالي بالترتيب (يدور): لمسة واحدة على العداد تكفي للتبديل. */
    fun next(): RpmGaugeStyle = entries[(ordinal + 1) % entries.size]

    companion object {
        fun decode(code: String?): RpmGaugeStyle = entries.firstOrNull { it.code == code } ?: DEFAULT
    }
}

/** منطقة الدورات الحالية: تحدد لون القوس والحالة المكتوبة في التصميم الجديد. */
enum class RpmZone { NORMAL, HIGH, REDLINE }

/** حسابات العداد بلا أي اعتماد على الواجهة، كي تُختبر على الجهاز المحلي. */
object RpmGaugeMath {
    /** زاوية بداية القوس بالدرجات (0 = الساعة 3، وتزداد مع عقارب الساعة). */
    const val START_DEG = 150f
    /** امتداد القوس الكلي بالدرجات. */
    const val SWEEP_DEG = 240f
    const val MAX_RPM = 8000f
    /** بداية المنطقة الحمراء (6500 من 8000). */
    const val REDLINE_FRAC = 0.8125f
    /** بداية المنطقة المرتفعة (5500 من 8000). */
    const val HIGH_FRAC = 0.6875f

    /** نسبة الدورات من المقياس، محصورة بين 0 و1؛ القيمة المفقودة أو غير الصالحة تعني 0. */
    fun fraction(rpm: Float?, max: Float = MAX_RPM): Float {
        if (rpm == null || rpm.isNaN() || max <= 0f) return 0f
        return (rpm / max).coerceIn(0f, 1f)
    }

    /** عدد القطع المضاءة من [total] في التصميم المقسّم. */
    fun litSegments(rpm: Float?, total: Int): Int = (fraction(rpm) * total).roundToInt().coerceIn(0, total)

    fun zone(rpm: Float?): RpmZone {
        val f = fraction(rpm)
        return when {
            f >= REDLINE_FRAC -> RpmZone.REDLINE
            f >= HIGH_FRAC -> RpmZone.HIGH
            else -> RpmZone.NORMAL
        }
    }

    /** الزاوية (بالدرجات) التي تقابل [frac] من المقياس. */
    fun angleAt(frac: Float): Float = START_DEG + SWEEP_DEG * frac.coerceIn(0f, 1f)

    /** النص المعروض للدورات: "--" إن لم تتوفر قراءة. */
    fun label(rpm: Float?): String =
        if (rpm == null || rpm.isNaN()) "--" else rpm.roundToInt().toString()
}
