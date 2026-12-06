package com.obddoctor.obd

/**
 * حساب استهلاك الوقود.
 *
 * الطريقة الأساسية تعتمد على حساس تدفق الهواء (MAF): الجهاز يعطي كتلة الهواء
 * الداخلة بالغرام في الثانية. منها تُحسب كتلة الوقود المستهلَك بقسمة النسبة
 * stoichiometric (نسبة الهواء إلى الوقود بالكتلة)، ثم حجمه بقسمته على كثافة
 * الوقود، ثم يُشتق منه الاستهلاك لكل 100 كم من السرعة.
 *
 * والبديل هو PID 5E (معدل ضخ الوقود باللتر/ساعة) وهو متاح في سيارات كثيرة
 * بما فيها بعض الديزل التي لا تقرأ MAF.
 *
 * كل القيم_native تُحسب من قراءات خام، فلا يتأثر_accuracy بتغيير وحدة العرض.
 */
object FuelCalc {
    /** نسبة الهواء إلى الوقود بالكتلة (stoichiometric). */
    const val AFR_GASOLINE = 14.7f
    const val AFR_DIESEL = 14.5f

    /** كثافة الوقود بالغرام لكل لتر. */
    const val DENSITY_GASOLINE = 745f
    const val DENSITY_DIESEL = 832f

    /** أدنى سرعة تُعد عندها النتيجة ذات معنى (تحتها تكون السيارة واقفة أو زحفت). */
    const val MIN_SPEED_KMH = 8f

    /** أقصى استهلاك مقبول باللتر لكل 100 كم؛ ما فوقه بيانات تالفة. */
    const val MAX_L100KM = 60f

    /** حجم الوقود المتدفق باللتر في الساعة من تدفق الهواء (g/s). */
    fun litersPerHour(mafGps: Float, diesel: Boolean): Float? {
        if (!mafGps.isFinite() || mafGps <= 0f) return null
        val afr = if (diesel) AFR_DIESEL else AFR_GASOLINE
        val density = if (diesel) DENSITY_DIESEL else DENSITY_GASOLINE
        val litersPerSecond = (mafGps / afr) / density
        if (!litersPerSecond.isFinite()) return null
        return litersPerSecond * 3600f
    }

    /** الاستهلاك باللتر لكل 100 كم من MAF والسرعة. */
    fun litersPer100km(mafGps: Float, speedKmh: Float, diesel: Boolean): Float? {
        val lph = litersPerHour(mafGps, diesel) ?: return null
        return litersPer100kmFromRate(lph, speedKmh)
    }

    /**
     * الاستهلاك باللتر لكل 100 كم من معدل الضخ (لتر/ساعة) والسرعة.
     * يُستخدم كمصدر بديل حين لا يوجد MAF (كثير من سيارات الديزل).
     */
    fun litersPer100kmFromRate(litersPerHour: Float, speedKmh: Float): Float? {
        if (!speedKmh.isFinite() || speedKmh < MIN_SPEED_KMH) return null
        if (!litersPerHour.isFinite() || litersPerHour <= 0f) return null
        val v = litersPerHour / speedKmh * 100f
        if (!v.isFinite() || v <= 0f || v > MAX_L100KM) return null
        return v
    }

    /** تحويل الاستهلاك من L/100km إلى mpg (أمريكي). */
    fun mpg(l100km: Float): Float? =
        if (!l100km.isFinite() || l100km <= 0f) null else Units.MPG_PER_L100KM / l100km

    /** تحويل mpg (أمريكي) إلى L/100km. */
    fun l100kmFromMpg(mpg: Float): Float? =
        if (!mpg.isFinite() || mpg <= 0f) null else Units.MPG_PER_L100KM / mpg
}
