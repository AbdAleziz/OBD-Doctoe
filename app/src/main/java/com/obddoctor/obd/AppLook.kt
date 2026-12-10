package com.obddoctor.obd

/**
 * أشكال التطبيق التي يختار منها المستخدم عند أول تشغيل ويبدّلها من «إضافات ← المظهر».
 * يُحفظ [code] في الإعدادات، وأي قيمة مجهولة تُعامَل كأنها «لم يُختر بعد» فيُعرض الاختيار من جديد.
 */
enum class AppLook(val code: String) {
    /** التصميم الأصلي: بطاقات زجاجية شفافة. */
    GLASS("glass"),

    /** كوكبيت: داكن أنظف، عداد دورات بقوس من الشرطات ومنطقة حمراء. */
    COCKPIT("cockpit"),

    /** غروب: تدرّج من البنفسجي إلى البرتقالي ومؤشر دورات أفقي. */
    SUNSET("sunset");

    /**
     * القراءات الأربع في الشبكة 2×2 تحت العداد (الأولى في أعلى اليمين).
     * فارغة في الشكل الزجاجي لأنه يعرض كل عناصر لوحة الحالة كما هي.
     */
    val keyPids: List<Pid>
        get() = when (this) {
            GLASS -> emptyList()
            COCKPIT -> listOf(Pid.COOLANT, Pid.VOLTS, Pid.INTAKE_TEMP, Pid.LOAD)
            SUNSET -> listOf(Pid.SPEED, Pid.COOLANT, Pid.VOLTS, Pid.LOAD)
        }

    companion object {
        /** null إن لم يُحفظ اختيار صالح: أي المستخدم لم يختر شكلاً بعد. */
        fun decode(code: String?): AppLook? = entries.firstOrNull { it.code == code }
    }
}
