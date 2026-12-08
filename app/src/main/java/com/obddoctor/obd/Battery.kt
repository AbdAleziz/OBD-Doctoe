package com.obddoctor.obd

/**
 * تقدير حالة الجهد بعد القياس: جيد، ضعيف، سيء، أو غير معروف (لا قياس).
 */
enum class BatteryRating {
    GOOD,
    WEAK,
    BAD,
    UNKNOWN,
}

/**
 * سبب محتمل مرتبط بنتيجة القياس (يُترجم إلى نص عربي في الواجهة).
 * السبب ليس تشخيصاً: هو_hint الذي يوجّه الفني إلى الخطوة التالية.
 */
enum class BatteryCause {
    /** كل شيء ضمن الحدود. */
    OK,
    /** البطارية فارغة (أقل من 12 فولت). */
    BATTERY_DISCHARGED,
    /** البطارية ضعيفة وتحتاج شحناً. */
    BATTERY_WEAK,
    /** هبوط الجهد أثناء التقليب: بطارية ضعيفة أو Starter. */
    STARTER_VOLTAGE_DROP,
    /** المولد لا يشحن جيداً. */
    ALTERNATOR_NOT_CHARGING,
    /** شحن زائد: خلل في منظّم المولد. */
    ALTERNATOR_OVERCHARGING,
    /** قياس ناقص. */
    UNKNOWN,
}

/**
 * حكم قيم الجهد لبطارية 12 فولت.
 *
 * الحدود ثوابت في مكان واحد ليسهل تعديلها، والحكم دالة نقية بلا أندرويد
 * فتخضع لاختبارات وحدة.
 *
 *  - ساكن (المحرك متوقف): 12.4 فأكثر = جيد، 12.0–12.4 = ضعيف، أقل = فارغ.
 *  - التقليب: 9.6 فأكثر = مقبول، أقل = هبوط جهد (بطارية/ستارت).
 *    (وأقل من [CRANK_MIN_BAD] نعتبره سيئاً: هبوط شديد لا يُترك للفني.)
 *  - تشغيل: 13.5–14.8 = جيد، أقل من 13.2 = المولد لا يشحن، أكثر من 15.0 = شحن زائد.
 */
object BatteryJudge {

    /** أقل جهد ساكن يُعدّ جيداً. */
    const val RESTING_GOOD = 12.4f

    /** أقل جهد ساكن يعتبر البطارية ضعيفة (تحتاج شحناً). */
    const val RESTING_WEAK = 12.0f

    /** أقل جهد أثناء التقليب يُعدّ مقبولاً. */
    const val CRANK_MIN_OK = 9.6f

    /** أقل جهد أثناء التقريب يُعدّ سيئاً (هبوط شديد). */
    const val CRANK_MIN_BAD = 6.0f

    /** أقل جهد عند تشغيل المحرك يعتبر شحناً سليماً. */
    const val RUNNING_MIN_OK = 13.5f

    /** أعلى جهد عند تشغيل المحرك يعتبر شحناً سليماً. */
    const val RUNNING_MAX_OK = 14.8f

    /** أقل جهد عند التشغيل يعني أن المولد لا يشحن جيداً. */
    const val RUNNING_LOW_BAD = 13.2f

    /** أعلى جهد عند التشغيل يعني شحناً زائداً (خلل المنظّم). */
    const val RUNNING_HIGH_BAD = 15.0f

    /** حكم الجهد الساكن (المحرك متوقف). */
    fun rateResting(v: Float): BatteryRating = when {
        v >= RESTING_GOOD -> BatteryRating.GOOD
        v >= RESTING_WEAK -> BatteryRating.WEAK
        else -> BatteryRating.BAD
    }

    /** حكم أقل جهد لوحظ أثناء التقليب. */
    fun rateCranking(v: Float): BatteryRating = when {
        v >= CRANK_MIN_OK -> BatteryRating.GOOD
        v >= CRANK_MIN_BAD -> BatteryRating.WEAK
        else -> BatteryRating.BAD
    }

    /** حكم جهد التشغيل (المحرك دائر). */
    fun rateRunning(v: Float): BatteryRating = when {
        v > RUNNING_HIGH_BAD -> BatteryRating.BAD
        v >= RUNNING_MIN_OK && v <= RUNNING_MAX_OK -> BatteryRating.GOOD
        v < RUNNING_LOW_BAD -> BatteryRating.BAD
        else -> BatteryRating.WEAK
    }

    /** الحكم العام: أضعف خطوة هي أضعف النتيجة (سيء dominates). */
    fun overall(resting: Float?, cranking: Float?, running: Float?): BatteryRating {
        val rates = ArrayList<BatteryRating>(3)
        resting?.let { rates += rateResting(it) }
        cranking?.let { rates += rateCranking(it) }
        running?.let { rates += rateRunning(it) }
        if (rates.isEmpty()) return BatteryRating.UNKNOWN
        if (rates.any { it == BatteryRating.BAD }) return BatteryRating.BAD
        if (rates.any { it == BatteryRating.WEAK }) return BatteryRating.WEAK
        return BatteryRating.GOOD
    }

    /** السبب المحتمل: أول خلل يُكتشف (الأخطر أولاً). */
    fun cause(resting: Float?, cranking: Float?, running: Float?): BatteryCause = when {
        resting == null && cranking == null && running == null -> BatteryCause.UNKNOWN
        running != null && running > RUNNING_HIGH_BAD -> BatteryCause.ALTERNATOR_OVERCHARGING
        running != null && running < RUNNING_LOW_BAD -> BatteryCause.ALTERNATOR_NOT_CHARGING
        cranking != null && cranking < CRANK_MIN_OK -> BatteryCause.STARTER_VOLTAGE_DROP
        resting != null && resting < RESTING_WEAK -> BatteryCause.BATTERY_DISCHARGED
        resting != null && resting < RESTING_GOOD -> BatteryCause.BATTERY_WEAK
        else -> BatteryCause.OK
    }
}
