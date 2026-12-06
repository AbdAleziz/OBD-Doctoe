package com.obddoctor.obd

/**
 * حدود التنبيه التي يختارها المستخدم بدل الحدود الثابتة.
 *
 * تُخزَّن دائماً بوحدات السيارة الأصلية (°C، rpm، V، %) حتى لا تتغير دقة المقارنة
 * مهما غيّر المستخدم وحدة العرض؛ التحويل إلى العرض (مثل فهرنهايت) يحدث وقت العرض فقط.
 */
data class Thresholds(
    val coolantWarn: Float = 105f,
    val coolantBad: Float = 115f,
    val oilTempWarn: Float = 125f,
    val oilTempBad: Float = 140f,
    val intakeTempWarn: Float = 65f,
    val intakeTempBad: Float = 85f,
    val rpmWarn: Float = 5500f,
    val rpmBad: Float = 6500f,
    val voltsLowWarn: Float = 12.0f,
    val voltsLowBad: Float = 11.5f,
    val voltsHighWarn: Float = 14.9f,
    val voltsHighBad: Float = 15.5f,
    val trimWarn: Float = 10f,
    val trimBad: Float = 20f,
) {
    /** حد الإنذار الخاص بالحساس، أو null إن لم يكن له حد. */
    fun warnFor(pid: Pid): Float? = when (pid) {
        Pid.COOLANT -> coolantWarn
        Pid.OIL_TEMP -> oilTempWarn
        Pid.INTAKE_TEMP -> intakeTempWarn
        Pid.RPM -> rpmWarn
        Pid.SHORT_TRIM, Pid.LONG_TRIM -> trimWarn
        else -> null
    }

    /** حد الخطر الخاص بالحساس، أو null إن لم يكن له حد. */
    fun badFor(pid: Pid): Float? = when (pid) {
        Pid.COOLANT -> coolantBad
        Pid.OIL_TEMP -> oilTempBad
        Pid.INTAKE_TEMP -> intakeTempBad
        Pid.RPM -> rpmBad
        Pid.SHORT_TRIM, Pid.LONG_TRIM -> trimBad
        else -> null
    }

    companion object {
        /** ترتيب الحقول ثابت: يُستخدم في الترميز وفك الترميز. */
        private fun fields(t: Thresholds) = listOf(
            t.coolantWarn, t.coolantBad, t.oilTempWarn, t.oilTempBad,
            t.intakeTempWarn, t.intakeTempBad, t.rpmWarn, t.rpmBad,
            t.voltsLowWarn, t.voltsLowBad, t.voltsHighWarn, t.voltsHighBad,
            t.trimWarn, t.trimBad,
        )

        fun encode(t: Thresholds): String = fields(t).joinToString(",")

        /** يرجع null إذا النص تالف أو ناقص، فيُستخدم الافتراضي. */
        fun decode(s: String?): Thresholds? {
            if (s.isNullOrBlank()) return null
            val parts = s.split(",")
            if (parts.size < 14) return null
            val v = parts.map { it.trim().toFloatOrNull() ?: return null }
            return Thresholds(
                coolantWarn = v[0], coolantBad = v[1],
                oilTempWarn = v[2], oilTempBad = v[3],
                intakeTempWarn = v[4], intakeTempBad = v[5],
                rpmWarn = v[6], rpmBad = v[7],
                voltsLowWarn = v[8], voltsLowBad = v[9],
                voltsHighWarn = v[10], voltsHighBad = v[11],
                trimWarn = v[12], trimBad = v[13],
            )
        }
    }
}
