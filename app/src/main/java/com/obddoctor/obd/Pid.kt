package com.obddoctor.obd

import androidx.annotation.StringRes
import com.obddoctor.R

/** تصنيف الحساس لعرضه في الشاشة المناسبة. */
enum class Group(@StringRes val labelRes: Int) {
    ENGINE(R.string.group_engine),
    FUEL(R.string.group_fuel),
    ELECTRIC(R.string.group_electric),
    EMISSION(R.string.group_emission),
    OTHER(R.string.group_other),
}

/**
 * جدول حساسات OBD2 (Mode 01) بمعادلات الحساب الرسمية وحدود المعقولية.
 * أي قيمة خارج min/max تُعتبر بيانات تالفة وتُرفض بدل عرضها.
 *
 * ملاحظة: يجب أن تغطي الحدود أقصى قيمة تنتجها المعادلة نفسها، وإلا رُفضت قراءة صحيحة
 * (مثل تعديل الوقود عند البايت 255 = +99.22%).
 *
 * [dimension] يحدد بُعد القياس فتُحوَّل القيمة المعروضة حسب تفضيلات المستخدم،
 * بينما تبقى القيمة المخزَّنة بوحدتها الأصلية (SI) كي لا تتغير دقة الحسابات.
 *
 * [derived] يعني أن القياس يُحسب داخل التطبيق (لا يُقرأ من وحدة التحكم)،
 * فلا يُطلب أبداً من السيارة.
 */
enum class Pid(
    val id: String,
    @StringRes val labelRes: Int,
    val unit: String,
    val bytes: Int,
    val min: Float,
    val max: Float,
    val digits: Int,
    val group: Group,
    val calc: (List<Int>) -> Float,
    val dimension: Dimension = Dimension.NONE,
    val derived: Boolean = false,
) {
    RPM("0C", R.string.pid_rpm, "rpm", 2, 0f, 10000f, 0, Group.ENGINE, { b -> (b[0] * 256 + b[1]) / 4f }),
    SPEED("0D", R.string.pid_speed, "km/h", 1, 0f, 255f, 0, Group.ENGINE, { b -> b[0].toFloat() }, Dimension.SPEED),
    COOLANT("05", R.string.pid_coolant, "°C", 1, -40f, 150f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }, Dimension.TEMPERATURE),
    LOAD("04", R.string.pid_load, "%", 1, 0f, 100f, 1, Group.ENGINE, { b -> b[0] * 100f / 255f }),
    THROTTLE("11", R.string.pid_throttle, "%", 1, 0f, 100f, 1, Group.ENGINE, { b -> b[0] * 100f / 255f }),
    CMD_THROTTLE("4C", R.string.pid_cmd_throttle, "%", 1, 0f, 100f, 1, Group.ENGINE, { b -> b[0] * 100f / 255f }),
    INTAKE_TEMP("0F", R.string.pid_intake_temp, "°C", 1, -40f, 150f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }, Dimension.TEMPERATURE),
    MAF("10", R.string.pid_maf, "g/s", 2, 0f, 655.35f, 2, Group.ENGINE, { b -> (b[0] * 256 + b[1]) / 100f }),
    MAP("0B", R.string.pid_map, "kPa", 1, 0f, 255f, 0, Group.ENGINE, { b -> b[0].toFloat() }, Dimension.PRESSURE),
    TIMING("0E", R.string.pid_timing, "°", 1, -64f, 64f, 1, Group.ENGINE, { b -> b[0] / 2f - 64f }),
    RUNTIME("1F", R.string.pid_runtime, "s", 2, 0f, 65535f, 0, Group.ENGINE, { b -> (b[0] * 256 + b[1]).toFloat() }),
    VOLTS("42", R.string.pid_volts, "V", 2, 0f, 16f, 2, Group.ELECTRIC, { b -> (b[0] * 256 + b[1]) / 1000f }),
    AMBIENT("46", R.string.pid_ambient, "°C", 1, -40f, 100f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }, Dimension.TEMPERATURE),
    FUEL_LEVEL("2F", R.string.pid_fuel_level, "%", 1, 0f, 100f, 1, Group.FUEL, { b -> b[0] * 100f / 255f }),
    SHORT_TRIM("06", R.string.pid_short_trim, "%", 1, -100f, 99.25f, 1, Group.FUEL, { b -> (b[0] - 128) * 100f / 128f }),
    LONG_TRIM("07", R.string.pid_long_trim, "%", 1, -100f, 99.25f, 1, Group.FUEL, { b -> (b[0] - 128) * 100f / 128f }),
    FUEL_PRESSURE("0A", R.string.pid_fuel_pressure, "kPa", 1, 0f, 765f, 0, Group.FUEL, { b -> b[0] * 3f }, Dimension.PRESSURE),
    OIL_TEMP("5C", R.string.pid_oil_temp, "°C", 1, -40f, 210f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }, Dimension.TEMPERATURE),
    ECONOMY("5E", R.string.pid_economy, "L/h", 2, 0f, 3276.75f, 2, Group.FUEL, { b -> (b[0] * 256 + b[1]) / 20f }, Dimension.FUEL_RATE),
    DIST_MIL("21", R.string.pid_dist_mil, "km", 2, 0f, 65535f, 0, Group.OTHER, { b -> (b[0] * 256 + b[1]).toFloat() }),
    DIST_CLEAR("31", R.string.pid_dist_clear, "km", 2, 0f, 65535f, 0, Group.OTHER, { b -> (b[0] * 256 + b[1]).toFloat() }),
    WARMUPS("30", R.string.pid_warmups, "", 1, 0f, 255f, 0, Group.OTHER, { b -> b[0].toFloat() }),
    MIL_TIME("4D", R.string.pid_mil_time, "min", 2, 0f, 65535f, 0, Group.OTHER, { b -> (b[0] * 256 + b[1]).toFloat() }),
    RUNTIME_CLEAR("4E", R.string.pid_runtime_clear, "min", 2, 0f, 65535f, 0, Group.OTHER, { b -> (b[0] * 256 + b[1]).toFloat() }),

    // ---------------- حساسات الديزل وأنواع الوقود ----------------
    /** PID 51: نوع الوقود (0x04 = ديزل). أدق من بت «احتراق بالضغط» في PID 01. */
    FUEL_TYPE("51", R.string.pid_fuel_type, "", 1, 0f, 255f, 0, Group.FUEL, { b -> b[0].toFloat() }),
    /** PID 23: ضغط قضيب الوقود (ديزل / بنزين الحقن المباشر) بالكيلو باسكال. */
    RAIL_PRESSURE("23", R.string.pid_rail_pressure, "kPa", 2, 0f, 655350f, 0, Group.FUEL, { b -> (b[0] * 256 + b[1]) * 10f }, Dimension.PRESSURE),
    /** PID 22: ضغط قضيب الوقود نسبةً إلى تفريغ المانيفولد (بنزين الحقن المباشر). */
    RAIL_PRESSURE_VAC("22", R.string.pid_rail_pressure_vac, "kPa", 2, 0f, 5177.27f, 1, Group.FUEL, { b -> (b[0] * 256 + b[1]) * 0.079f }, Dimension.PRESSURE),
    /** PID 3F: حرارة وقود المحرك (ديزل). */
    FUEL_TEMP("3F", R.string.pid_fuel_temp, "°C", 1, -40f, 215f, 1, Group.FUEL, { b -> (b[0] - 40).toFloat() }, Dimension.TEMPERATURE),
    /** PID 52: نسبة الإيثانول في الوقود. */
    ETHANOL("52", R.string.pid_ethanol, "%", 1, 0f, 100f, 1, Group.FUEL, { b -> b[0] * 100f / 255f }),

    // ---------------- قياسات محسوبة داخل التطبيق ----------------
    /** الاستهلاك لكل 100 كم: يُحسب من MAF والسرعة (أو من معدل الضخ PID 5E). */
    FUEL_PER_100KM("F1", R.string.pid_fuel_per_100km, "L/100km", 0, 0f, 60f, 1, Group.FUEL, { 0f }, Dimension.FUEL_PER_DISTANCE, true),
    /** حجم الوقود المستهلك خلال الجلسة (بتر). */
    FUEL_USED("F2", R.string.pid_fuel_used, "L", 0, 0f, 9999f, 2, Group.FUEL, { 0f }, Dimension.VOLUME, true),
    ;

    /** القياسات المحسوبة محلياً (لا تُقرأ من وحدة التحكم). */
    val isDerived: Boolean get() = derived

    companion object {
        /** أسماء أنواع الوقود حسب PID 51 (القيمة السداسية العشرية) — المصدر: [FuelType]. */
        val FUEL_TYPE_NAMES = FuelType.NAMES
    }
}
