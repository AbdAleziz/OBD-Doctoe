package com.obddoctor.obd

/**
 * نظام الوحدات: تحويل القراءات المعروضة بين النظام المتري (km/h، °C، kPa، L/100km)
 * والنظام الإمبراطوري (mph، °F، psi، mpg).
 *
 * كل بُعد (سرعة، حرارة، ضغط، استهلاك، حجم) له اختيار مستقل، لأن السائق قد يريد
 * ميلاً على الساعة مع فهرنهايت، فلماذا نمنعه؟ التحويل يقع على قيمة العرض فقط:
 * القيم المخزَّنة والحسوبة تبقى بوحداتها الأصلية (SI) كي لا تتغير الدقة.
 */

/** قياس متري أو إمبراطوري. */
enum class UnitSet { METRIC, IMPERIAL }

/** بُعد القياس: يحدد كيف تُحوَّل القيمة وما وحدتها المعروضة. */
enum class Dimension {
    /** وحدة ثابتة لا تُحوَّل (٪، rpm، V، g/s، min...). */
    NONE,
    /** km/h ↔ mph */
    SPEED,
    /** °C ↔ °F */
    TEMPERATURE,
    /** kPa ↔ psi */
    PRESSURE,
    /** L/100km ↔ mpg */
    FUEL_PER_DISTANCE,
    /** L/h ↔ gal/h */
    FUEL_RATE,
    /** L ↔ gal */
    VOLUME,
}

/** تفضيلات الوحدات المحفوظة: لكل بُعد اختيار مستقل. */
data class UnitPrefs(
    val speed: UnitSet = UnitSet.METRIC,
    val temperature: UnitSet = UnitSet.METRIC,
    val pressure: UnitSet = UnitSet.METRIC,
    val fuel: UnitSet = UnitSet.METRIC,
    val volume: UnitSet = UnitSet.METRIC,
) {
    fun forDimension(d: Dimension): UnitSet = when (d) {
        Dimension.SPEED -> speed
        Dimension.TEMPERATURE -> temperature
        Dimension.PRESSURE -> pressure
        Dimension.FUEL_PER_DISTANCE, Dimension.FUEL_RATE -> fuel
        Dimension.VOLUME -> volume
        Dimension.NONE -> UnitSet.METRIC
    }

    /** يغيّر اختيار بُعد واحد. */
    fun with(d: Dimension, s: UnitSet): UnitPrefs = when (d) {
        Dimension.SPEED -> copy(speed = s)
        Dimension.TEMPERATURE -> copy(temperature = s)
        Dimension.PRESSURE -> copy(pressure = s)
        Dimension.FUEL_PER_DISTANCE, Dimension.FUEL_RATE -> copy(fuel = s)
        Dimension.VOLUME -> copy(volume = s)
        Dimension.NONE -> this
    }

    /** يطبّق اختياراً واحداً على كل الأبعاد (زر «متري/إمبراطوري»). */
    fun all(s: UnitSet): UnitPrefs =
        copy(speed = s, temperature = s, pressure = s, fuel = s, volume = s)

    /** ترميز مضغوط للحفظ: خمسة أحرف M (متري) أو I (إمبراطوري). */
    fun encode(): String = listOf(speed, temperature, pressure, fuel, volume)
        .joinToString("") { if (it == UnitSet.IMPERIAL) "I" else "M" }

    companion object {
        /** يرجع null إذا النص تالف، فيُستخدم الافتراضي. */
        fun decode(s: String?): UnitPrefs? {
            val v = s?.trim()?.uppercase() ?: return null
            if (v.length < 5) return null
            fun at(i: Int): UnitSet = if (v[i] == 'I') UnitSet.IMPERIAL else UnitSet.METRIC
            return UnitPrefs(at(0), at(1), at(2), at(3), at(4))
        }
    }
}

/** ثوابت التحويل والتحويلات نفسها. */
object Units {
    /** ميل واحد = 1.609344 كم. */
    const val KM_PER_MILE = 1.609344f
    /** واحد psi = 6.894757293 kPa. */
    const val KPA_PER_PSI = 6.894757293f
    /** الغالون الأمريكي = 3.785411784 لتر. */
    const val LITERS_PER_US_GALLON = 3.785411784f
    /** معامل تحويل L/100km إلى mpg (أمريكي): 100 كم لكل 235.214583 لتر = ميل واحد لكل جالون. */
    const val MPG_PER_L100KM = 235.214583f

    /** يحوّل قيمة خام (بوحدتها الأصلية) إلى وحدة العرض. */
    fun convert(v: Float, d: Dimension, prefs: UnitPrefs): Float {
        if (!v.isFinite()) return v
        val imperial = prefs.forDimension(d) == UnitSet.IMPERIAL
        return when (d) {
            Dimension.NONE -> v
            Dimension.SPEED -> if (imperial) v / KM_PER_MILE else v
            Dimension.TEMPERATURE -> if (imperial) v * 9f / 5f + 32f else v
            Dimension.PRESSURE -> if (imperial) v / KPA_PER_PSI else v
            Dimension.FUEL_PER_DISTANCE -> if (imperial && v > 0f) MPG_PER_L100KM / v else v
            Dimension.FUEL_RATE -> if (imperial) v / LITERS_PER_US_GALLON else v
            Dimension.VOLUME -> if (imperial) v / LITERS_PER_US_GALLON else v
        }
    }

    /** وحدة العرض لبُعد معيّن. */
    fun unit(d: Dimension, prefs: UnitPrefs, fallback: String = ""): String {
        val imperial = prefs.forDimension(d) == UnitSet.IMPERIAL
        return when (d) {
            Dimension.NONE -> fallback
            Dimension.SPEED -> if (imperial) "mph" else "km/h"
            Dimension.TEMPERATURE -> if (imperial) "°F" else "°C"
            Dimension.PRESSURE -> if (imperial) "psi" else "kPa"
            Dimension.FUEL_PER_DISTANCE -> if (imperial) "mpg" else "L/100km"
            Dimension.FUEL_RATE -> if (imperial) "gal/h" else "L/h"
            Dimension.VOLUME -> if (imperial) "gal" else "L"
        }
    }

    /** يحوّل قيمة حرارة معروضة إلى الوحدة الأصلية (°C) لتخزينها. */
    fun toNativeTemperature(display: Float, prefs: UnitPrefs): Float =
        if (prefs.temperature == UnitSet.IMPERIAL) (display - 32f) * 5f / 9f else display

    /** يحوّل قيمة ضغط معروضة (psi) إلى الوحدة الأصلية (kPa). */
    fun toNativePressure(display: Float, prefs: UnitPrefs): Float =
        if (prefs.pressure == UnitSet.IMPERIAL) display * KPA_PER_PSI else display
}
