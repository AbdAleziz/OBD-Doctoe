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

    // ---------------- مجموعات الحساسات الموسّعة ----------------
    FUEL_AIR(R.string.group_fuel_air),
    OXYGEN(R.string.group_oxygen),
    EGR(R.string.group_egr),
    EXHAUST(R.string.group_exhaust),
    TURBO(R.string.group_turbo),
    DIESEL(R.string.group_diesel),
    PEDAL(R.string.group_pedal),
}

/**
 * نوع القيمة التي يعطيها الـ PID:
 *  - [MEASURE]: قياس رقمي يُحوَّل بصيغته.
 *  - [PRESENCE]: قناع وجود حساسات (0x13 و0x1D): القيمة قناع بتات لا رقم قياس.
 *  - [RAW]: لا توجد صيغة قياسية منشورة لبياناته، فيُعرض خامه السداسي فقط ولا تُخترع له قيمة.
 */
enum class PidKind {
    MEASURE,
    PRESENCE,

    /** رمز معدود لا رقم قياس (0x03: حالة نظام الوقود): يُعرض وصفاً لا عدداً. */
    STATUS,

    /** لا توجد صيغة قياسية منشورة لبياناته، فيُعرض خامه السداسي فقط ولا تُخترع له قيمة. */
    RAW,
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
 *
 * [offset] و[pidBytes] لازمَين لأن بعض الـ PIDs ترجع أكثر من قياس في رد واحد:
 * مثل 0x24 (نسبة لامدا في البايتين AB وجهد في CD) و0x14 (جهد في A وتعديل وقود في B)
 * و0x78 (أربعة حساسات عادم). فصفوف الـ PID الواحد تشترك في الطلب وتختلف في التقطيع:
 * [id] هو الـ PID المطلوب من الوحدة (نص واحد يطلبه عدة صفوف)، و[offset] يحدد من أي بايت
 * يبدأ هذا الصف داخل رد الـ PID، و[pidBytes] هو طول رد الـ PID كاملاً.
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
    /** نوع القيمة: قياس، أو قناع حضور حساسات، أو بيانات خام بلا صيغة قياسية. */
    val kind: PidKind = PidKind.MEASURE,
    /** أول بايت من رد الـ PID الذي يبدأ عنده هذا الصف. */
    val offset: Int = 0,
    /** عدد بايتات رد الـ PID كاملاً (للمشاركة بين صفوف الـ PID الواحد). */
    val pidBytes: Int = bytes,
    /** المدى الطبيعي المعروف للقراءة إن كان معروفاً، وإلا null. */
    val normal: Pair<Float, Float>? = null,
    /**
     * هل قراءة هذا PID موثّقة؟
     *
     * false يعني «تجريبي»: صيغته أو موضع بايتاته غير مؤكد، فيُوسم في الواجهة
     * ولا يُعتمد في أي تحليل أو حكم. المصدر الأساسي للتيربو هو 0x0B (ضغط المانيفولد).
     */
    val verified: Boolean = true,
    /**
     * مجموعات إضافية يظهر فيها هذا الحساس.
     *
     * السبب: بعض الحساسات تخدم أكثر من نظام — ضغط المانيفولد (0x0B) يظهر في
     * نظام التيربو (لأنه يقيس ضغط العادم) وفي نظام المحرك معاً، فلا يختفي عن
     * السيارات التي لا تيربو فيها (بنزين طبيعي).
     */
    val alsoIn: List<Group> = emptyList(),
) {
    RPM("0C", R.string.pid_rpm, "rpm", 2, 0f, 10000f, 0, Group.ENGINE, { b -> (b[0] * 256 + b[1]) / 4f }),
    SPEED("0D", R.string.pid_speed, "km/h", 1, 0f, 255f, 0, Group.ENGINE, { b -> b[0].toFloat() }, Dimension.SPEED),
    COOLANT("05", R.string.pid_coolant, "°C", 1, -40f, 150f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }, Dimension.TEMPERATURE),
    LOAD("04", R.string.pid_load, "%", 1, 0f, 100f, 1, Group.ENGINE, { b -> b[0] * 100f / 255f }),
    THROTTLE("11", R.string.pid_throttle, "%", 1, 0f, 100f, 1, Group.ENGINE, { b -> b[0] * 100f / 255f }),
    CMD_THROTTLE("4C", R.string.pid_cmd_throttle, "%", 1, 0f, 100f, 1, Group.ENGINE, { b -> b[0] * 100f / 255f }),
    INTAKE_TEMP("0F", R.string.pid_intake_temp, "°C", 1, -40f, 150f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }, Dimension.TEMPERATURE),
    MAF("10", R.string.pid_maf, "g/s", 2, 0f, 655.35f, 2, Group.ENGINE, { b -> (b[0] * 256 + b[1]) / 100f }),
    /**
     * PID 0B: ضغط مانيفولد الهواء — المصدر الأساسي لحالة التيربو (يقيس ضغط العادم).
     *
     * يظهر في نظام التيربو (أساسي) وفي نظام المحرك معاً: فهو حساس هواء أساسي
     * لكل محرك، ولا يصح أن يختفي عن السيارات التي لا تيربو فيها.
     */
    MAP("0B", R.string.pid_map, "kPa", 1, 0f, 255f, 0, Group.TURBO, { b -> b[0].toFloat() },
        Dimension.PRESSURE, alsoIn = listOf(Group.ENGINE)),
    TIMING("0E", R.string.pid_timing, "°", 1, -64f, 64f, 1, Group.ENGINE, { b -> b[0] / 2f - 64f }),
    RUNTIME("1F", R.string.pid_runtime, "s", 2, 0f, 65535f, 0, Group.ENGINE, { b -> (b[0] * 256 + b[1]).toFloat() }),
    VOLTS("42", R.string.pid_volts, "V", 2, 0f, 32f, 2, Group.ELECTRIC, { b -> (b[0] * 256 + b[1]) / 1000f }),
    AMBIENT("46", R.string.pid_ambient, "°C", 1, -40f, 100f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }, Dimension.TEMPERATURE),
    FUEL_LEVEL("2F", R.string.pid_fuel_level, "%", 1, 0f, 100f, 1, Group.FUEL, { b -> b[0] * 100f / 255f }),
    /**
     * PID 03: حالة نظام الوقود — البايت الأول للبنك الأول.
     *
     * القيمة رمز معدود (مفتوحة/مغلقة) لا رقم قياس، فنعرضه وصفاً لا عدداً.
     * البايت الثاني (البنك الثاني) في صف مستقل: FUEL_SYSTEM_2.
     */
    FUEL_SYSTEM_1("03", R.string.pid_fuel_system_1,
        "", 1, 0f, 255f, 0, Group.FUEL, { b -> b[0].toFloat() },
        kind = PidKind.STATUS, pidBytes = 2),
    /** PID 03: حالة نظام الوقود — البايت الثاني للبنك الثاني. */
    FUEL_SYSTEM_2("03", R.string.pid_fuel_system_2,
        "", 1, 0f, 255f, 0, Group.FUEL, { b -> b[0].toFloat() },
        kind = PidKind.STATUS, offset = 1, pidBytes = 2),
    SHORT_TRIM("06", R.string.pid_short_trim, "%", 1, -100f, 99.25f, 1, Group.FUEL, { b -> (b[0] - 128) * 100f / 128f }),
    LONG_TRIM("07", R.string.pid_long_trim, "%", 1, -100f, 99.25f, 1, Group.FUEL, { b -> (b[0] - 128) * 100f / 128f }),
    /** PID 08: تعديل الوقود قصير المدى في البنك الثاني (نفس صيغة البنك الأول). */
    SHORT_TRIM_B2("08", R.string.pid_short_trim_b2,
        "%", 1, -100f, 99.25f, 1, Group.FUEL, { b -> (100f / 128f) * b[0] - 100f }),
    /** PID 09: تعديل الوقود طويل المدى في البنك الثاني (نفس صيغة البنك الأول). */
    LONG_TRIM_B2("09", R.string.pid_long_trim_b2,
        "%", 1, -100f, 99.25f, 1, Group.FUEL, { b -> (100f / 128f) * b[0] - 100f }),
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
    /** PID 52: نسبة الإيثانول في الوقود. */
    ETHANOL("52", R.string.pid_ethanol, "%", 1, 0f, 100f, 1, Group.FUEL, { b -> b[0] * 100f / 255f }),

    // ---------------- قياسات محسوبة داخل التطبيق ----------------
    /** الاستهلاك لكل 100 كم: يُحسب من MAF والسرعة (أو من معدل الضخ PID 5E). */
    FUEL_PER_100KM("F1", R.string.pid_fuel_per_100km, "L/100km", 0, 0f, 60f, 1, Group.FUEL, { 0f }, Dimension.FUEL_PER_DISTANCE, true),
    // ---------------- الحساسات الموسّعة (المرحلة الأولى) ----------------
    O2_SENSORS_2BANKS("13", R.string.pid_o2_sensors_2banks,
        "", 1, 0f, 255f, 0, Group.OXYGEN,
        { b -> b[0].toFloat() },
        kind = PidKind.PRESENCE,
    ),
    O2_SENSORS_4BANKS("1D", R.string.pid_o2_sensors_4banks,
        "", 1, 0f, 255f, 0, Group.OXYGEN,
        { b -> b[0].toFloat() },
        kind = PidKind.PRESENCE,
    ),
    O2_VOLT_1("14", R.string.pid_o2_volt_1,
        "V", 1, 0f, 1.275f, 3, Group.OXYGEN,
        { b -> b[0] / 200f },
        pidBytes = 2,
    ),
    O2_TRIM_1("14", R.string.pid_o2_trim_1,
        "%", 1, -100f, 99.2f, 1, Group.OXYGEN,
        { b -> (100f / 128f) * b[0] - 100f },
        offset = 1, pidBytes = 2,
    ),
    O2_VOLT_2("15", R.string.pid_o2_volt_2,
        "V", 1, 0f, 1.275f, 3, Group.OXYGEN,
        { b -> b[0] / 200f },
        pidBytes = 2,
    ),
    O2_TRIM_2("15", R.string.pid_o2_trim_2,
        "%", 1, -100f, 99.2f, 1, Group.OXYGEN,
        { b -> (100f / 128f) * b[0] - 100f },
        offset = 1, pidBytes = 2,
    ),
    O2_VOLT_3("16", R.string.pid_o2_volt_3,
        "V", 1, 0f, 1.275f, 3, Group.OXYGEN,
        { b -> b[0] / 200f },
        pidBytes = 2,
    ),
    O2_TRIM_3("16", R.string.pid_o2_trim_3,
        "%", 1, -100f, 99.2f, 1, Group.OXYGEN,
        { b -> (100f / 128f) * b[0] - 100f },
        offset = 1, pidBytes = 2,
    ),
    O2_VOLT_4("17", R.string.pid_o2_volt_4,
        "V", 1, 0f, 1.275f, 3, Group.OXYGEN,
        { b -> b[0] / 200f },
        pidBytes = 2,
    ),
    O2_TRIM_4("17", R.string.pid_o2_trim_4,
        "%", 1, -100f, 99.2f, 1, Group.OXYGEN,
        { b -> (100f / 128f) * b[0] - 100f },
        offset = 1, pidBytes = 2,
    ),
    O2_VOLT_5("18", R.string.pid_o2_volt_5,
        "V", 1, 0f, 1.275f, 3, Group.OXYGEN,
        { b -> b[0] / 200f },
        pidBytes = 2,
    ),
    O2_TRIM_5("18", R.string.pid_o2_trim_5,
        "%", 1, -100f, 99.2f, 1, Group.OXYGEN,
        { b -> (100f / 128f) * b[0] - 100f },
        offset = 1, pidBytes = 2,
    ),
    O2_VOLT_6("19", R.string.pid_o2_volt_6,
        "V", 1, 0f, 1.275f, 3, Group.OXYGEN,
        { b -> b[0] / 200f },
        pidBytes = 2,
    ),
    O2_TRIM_6("19", R.string.pid_o2_trim_6,
        "%", 1, -100f, 99.2f, 1, Group.OXYGEN,
        { b -> (100f / 128f) * b[0] - 100f },
        offset = 1, pidBytes = 2,
    ),
    O2_VOLT_7("1A", R.string.pid_o2_volt_7,
        "V", 1, 0f, 1.275f, 3, Group.OXYGEN,
        { b -> b[0] / 200f },
        pidBytes = 2,
    ),
    O2_TRIM_7("1A", R.string.pid_o2_trim_7,
        "%", 1, -100f, 99.2f, 1, Group.OXYGEN,
        { b -> (100f / 128f) * b[0] - 100f },
        offset = 1, pidBytes = 2,
    ),
    O2_VOLT_8("1B", R.string.pid_o2_volt_8,
        "V", 1, 0f, 1.275f, 3, Group.OXYGEN,
        { b -> b[0] / 200f },
        pidBytes = 2,
    ),
    O2_TRIM_8("1B", R.string.pid_o2_trim_8,
        "%", 1, -100f, 99.2f, 1, Group.OXYGEN,
        { b -> (100f / 128f) * b[0] - 100f },
        offset = 1, pidBytes = 2,
    ),
    O2_WIDE_LAMBDA_1("24", R.string.pid_o2_wide_lambda_1,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE_VOLT_1("24", R.string.pid_o2_wide_volt_1,
        "V", 2, 0f, 8f, 3, Group.OXYGEN,
        { b -> (8f / 65536f) * (b[0] * 256 + b[1]) },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE_LAMBDA_2("25", R.string.pid_o2_wide_lambda_2,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE_VOLT_2("25", R.string.pid_o2_wide_volt_2,
        "V", 2, 0f, 8f, 3, Group.OXYGEN,
        { b -> (8f / 65536f) * (b[0] * 256 + b[1]) },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE_LAMBDA_3("26", R.string.pid_o2_wide_lambda_3,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE_VOLT_3("26", R.string.pid_o2_wide_volt_3,
        "V", 2, 0f, 8f, 3, Group.OXYGEN,
        { b -> (8f / 65536f) * (b[0] * 256 + b[1]) },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE_LAMBDA_4("27", R.string.pid_o2_wide_lambda_4,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE_VOLT_4("27", R.string.pid_o2_wide_volt_4,
        "V", 2, 0f, 8f, 3, Group.OXYGEN,
        { b -> (8f / 65536f) * (b[0] * 256 + b[1]) },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE_LAMBDA_5("28", R.string.pid_o2_wide_lambda_5,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE_VOLT_5("28", R.string.pid_o2_wide_volt_5,
        "V", 2, 0f, 8f, 3, Group.OXYGEN,
        { b -> (8f / 65536f) * (b[0] * 256 + b[1]) },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE_LAMBDA_6("29", R.string.pid_o2_wide_lambda_6,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE_VOLT_6("29", R.string.pid_o2_wide_volt_6,
        "V", 2, 0f, 8f, 3, Group.OXYGEN,
        { b -> (8f / 65536f) * (b[0] * 256 + b[1]) },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE_LAMBDA_7("2A", R.string.pid_o2_wide_lambda_7,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE_VOLT_7("2A", R.string.pid_o2_wide_volt_7,
        "V", 2, 0f, 8f, 3, Group.OXYGEN,
        { b -> (8f / 65536f) * (b[0] * 256 + b[1]) },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE_LAMBDA_8("2B", R.string.pid_o2_wide_lambda_8,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE_VOLT_8("2B", R.string.pid_o2_wide_volt_8,
        "V", 2, 0f, 8f, 3, Group.OXYGEN,
        { b -> (8f / 65536f) * (b[0] * 256 + b[1]) },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE2_LAMBDA_1("34", R.string.pid_o2_wide2_lambda_1,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE2_CURRENT_1("34", R.string.pid_o2_wide2_current_1,
        "mA", 2, -128f, 128f, 2, Group.OXYGEN,
        { b -> (b[0] * 256 + b[1]) / 256f - 128f },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE2_LAMBDA_2("35", R.string.pid_o2_wide2_lambda_2,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE2_CURRENT_2("35", R.string.pid_o2_wide2_current_2,
        "mA", 2, -128f, 128f, 2, Group.OXYGEN,
        { b -> (b[0] * 256 + b[1]) / 256f - 128f },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE2_LAMBDA_3("36", R.string.pid_o2_wide2_lambda_3,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE2_CURRENT_3("36", R.string.pid_o2_wide2_current_3,
        "mA", 2, -128f, 128f, 2, Group.OXYGEN,
        { b -> (b[0] * 256 + b[1]) / 256f - 128f },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE2_LAMBDA_4("37", R.string.pid_o2_wide2_lambda_4,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE2_CURRENT_4("37", R.string.pid_o2_wide2_current_4,
        "mA", 2, -128f, 128f, 2, Group.OXYGEN,
        { b -> (b[0] * 256 + b[1]) / 256f - 128f },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE2_LAMBDA_5("38", R.string.pid_o2_wide2_lambda_5,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE2_CURRENT_5("38", R.string.pid_o2_wide2_current_5,
        "mA", 2, -128f, 128f, 2, Group.OXYGEN,
        { b -> (b[0] * 256 + b[1]) / 256f - 128f },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE2_LAMBDA_6("39", R.string.pid_o2_wide2_lambda_6,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE2_CURRENT_6("39", R.string.pid_o2_wide2_current_6,
        "mA", 2, -128f, 128f, 2, Group.OXYGEN,
        { b -> (b[0] * 256 + b[1]) / 256f - 128f },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE2_LAMBDA_7("3A", R.string.pid_o2_wide2_lambda_7,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE2_CURRENT_7("3A", R.string.pid_o2_wide2_current_7,
        "mA", 2, -128f, 128f, 2, Group.OXYGEN,
        { b -> (b[0] * 256 + b[1]) / 256f - 128f },
        offset = 2, pidBytes = 4,
    ),
    O2_WIDE2_LAMBDA_8("3B", R.string.pid_o2_wide2_lambda_8,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
        pidBytes = 4,
    ),
    O2_WIDE2_CURRENT_8("3B", R.string.pid_o2_wide2_current_8,
        "mA", 2, -128f, 128f, 2, Group.OXYGEN,
        { b -> (b[0] * 256 + b[1]) / 256f - 128f },
        offset = 2, pidBytes = 4,
    ),
    EQUIV_RATIO("44", R.string.pid_equiv_ratio,
        "ratio", 2, 0f, 2f, 3, Group.OXYGEN,
        { b -> (2f / 65536f) * (b[0] * 256 + b[1]) },
    ),
    EGR_COMMANDED("2C", R.string.pid_egr_commanded,
        "%", 1, 0f, 100f, 1, Group.EGR,
        { b -> 100f * b[0] / 255f },
    ),
    EGR_ERROR("2D", R.string.pid_egr_error,
        "%", 1, -100f, 99.25f, 1, Group.EGR,
        { b -> (100f / 128f) * b[0] - 100f },
    ),
    EGR_DIESEL("69", R.string.pid_egr_diesel,
        "", 7, 0f, 0f, 0, Group.EGR,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    CAT_TEMP_B1S1("3C", R.string.pid_cat_temp_b1s1,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        normal = 200f to 800f,
    ),
    CAT_TEMP_B2S1("3D", R.string.pid_cat_temp_b2s1,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        normal = 200f to 800f,
    ),
    CAT_TEMP_B1S2("3E", R.string.pid_cat_temp_b1s2,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        normal = 200f to 800f,
    ),
    CAT_TEMP_B2S2("3F", R.string.pid_cat_temp_b2s2,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        normal = 200f to 800f,
    ),
    EGT_B1S1("78", R.string.pid_egt_b1s1,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        offset = 1, pidBytes = 9, normal = 100f to 700f,
    ),
    EGT_B1S2("78", R.string.pid_egt_b1s2,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        offset = 3, pidBytes = 9, normal = 100f to 700f,
    ),
    EGT_B1S3("78", R.string.pid_egt_b1s3,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        offset = 5, pidBytes = 9, normal = 100f to 700f,
    ),
    EGT_B1S4("78", R.string.pid_egt_b1s4,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        offset = 7, pidBytes = 9, normal = 100f to 700f,
    ),
    EGT_B2S1("79", R.string.pid_egt_b2s1,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        offset = 1, pidBytes = 9, normal = 100f to 700f,
    ),
    EGT_B2S2("79", R.string.pid_egt_b2s2,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        offset = 3, pidBytes = 9, normal = 100f to 700f,
    ),
    EGT_B2S3("79", R.string.pid_egt_b2s3,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        offset = 5, pidBytes = 9, normal = 100f to 700f,
    ),
    EGT_B2S4("79", R.string.pid_egt_b2s4,
        "°C", 2, -40f, 6513.5f, 1, Group.EXHAUST,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        offset = 7, pidBytes = 9, normal = 100f to 700f,
    ),
    /**
     * PID 70: ضغط البوست (10 بايتات، المستشعر الأول في البايتين D وE).
     *
     * ⚠️ **غير موثّق (تجريبي):** المرجع يناقض نفسه — عمود الصيغة يقول «÷0.03125»
     * وعمود المدى يقول 2047.97 kPa (وهو ما يوافق «×0.03125»). طبّقتُ «×0.03125»
     * لأنّها المتّسقة مع المدى المعلن، والحدّ الأقصى 2047.97 kPa يرفض أي قيمة أكبر
     * فلا يظهر رقم خاطئ إن كانت السيارة ترسل بمقياس آخر.
     *
     * **لا يُعتمد في أي تحليل أو حكم** ([analysisSafe] = false).
     * المصدر الأساسي لحالة التيربو هو PID 0B (ضغط مانيفولد الهواء).
     */
    BOOST_PRESSURE("70", R.string.pid_boost_pressure,
        "kPa", 2, 0f, 2047.96875f, 1, Group.TURBO,
        { b -> (b[0] * 256 + b[1]) * 0.03125f },
        offset = 3, pidBytes = 10, verified = false,
    ),
    TURBO_INLET_PRESSURE("6F", R.string.pid_turbo_inlet_pressure,
        "", 3, 0f, 0f, 0, Group.TURBO,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    VGT_CONTROL("71", R.string.pid_vgt_control,
        "", 6, 0f, 0f, 0, Group.TURBO,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    WASTEGATE("72", R.string.pid_wastegate,
        "", 5, 0f, 0f, 0, Group.TURBO,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    EXHAUST_PRESSURE("73", R.string.pid_exhaust_pressure,
        "", 5, 0f, 0f, 0, Group.TURBO,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    TURBO_RPM("74", R.string.pid_turbo_rpm,
        "", 5, 0f, 0f, 0, Group.TURBO,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    TURBO_TEMP_1("75", R.string.pid_turbo_temp_1,
        "", 7, 0f, 0f, 0, Group.TURBO,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    TURBO_TEMP_2("76", R.string.pid_turbo_temp_2,
        "", 7, 0f, 0f, 0, Group.TURBO,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    CACT_TEMP("77", R.string.pid_cact_temp,
        "", 5, 0f, 0f, 0, Group.TURBO,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    DPF_DIFF_PRESSURE("7A", R.string.pid_dpf_diff_pressure,
        "", 7, 0f, 0f, 0, Group.DIESEL,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    DPF_STATUS("7B", R.string.pid_dpf_status,
        "", 7, 0f, 0f, 0, Group.DIESEL,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    DPF_TEMP("7C", R.string.pid_dpf_temp,
        "°C", 2, -40f, 6513.5f, 1, Group.DIESEL,
        { b -> (b[0] * 256 + b[1]) / 10f - 40f },
        offset = 1, pidBytes = 9, normal = 150f to 650f,
    ),
    NOX_NTE("7D", R.string.pid_nox_nte,
        "", 1, 0f, 0f, 0, Group.DIESEL,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    PM_NTE("7E", R.string.pid_pm_nte,
        "", 1, 0f, 0f, 0, Group.DIESEL,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    NOX_SENSOR("83", R.string.pid_nox_sensor,
        "", 9, 0f, 0f, 0, Group.DIESEL,
        { b -> b[0].toFloat() },
        kind = PidKind.RAW,
    ),
    RAIL_PRESSURE_ABS("59", R.string.pid_rail_pressure_abs,
        "kPa", 2, 0f, 655350f, 0, Group.DIESEL,
        { b -> (b[0] * 256 + b[1]) * 10f },
    ),
    INJECTION_TIMING("5D", R.string.pid_injection_timing,
        "°", 2, -210f, 302f, 1, Group.DIESEL,
        { b -> (b[0] * 256 + b[1]) / 128f - 210f },
    ),
    THROTTLE_RELATIVE("45", R.string.pid_throttle_relative,
        "%", 1, 0f, 100f, 1, Group.PEDAL,
        { b -> 100f * b[0] / 255f },
        normal = 0f to 100f,
    ),
    THROTTLE_ABS_B("47", R.string.pid_throttle_abs_b,
        "%", 1, 0f, 100f, 1, Group.PEDAL,
        { b -> 100f * b[0] / 255f },
        normal = 0f to 100f,
    ),
    THROTTLE_ABS_C("48", R.string.pid_throttle_abs_c,
        "%", 1, 0f, 100f, 1, Group.PEDAL,
        { b -> 100f * b[0] / 255f },
        normal = 0f to 100f,
    ),
    PEDAL_D("49", R.string.pid_pedal_d,
        "%", 1, 0f, 100f, 1, Group.PEDAL,
        { b -> 100f * b[0] / 255f },
        normal = 0f to 100f,
    ),
    PEDAL_E("4A", R.string.pid_pedal_e,
        "%", 1, 0f, 100f, 1, Group.PEDAL,
        { b -> 100f * b[0] / 255f },
        normal = 0f to 100f,
    ),
    PEDAL_F("4B", R.string.pid_pedal_f,
        "%", 1, 0f, 100f, 1, Group.PEDAL,
        { b -> 100f * b[0] / 255f },
        normal = 0f to 100f,
    ),
    PEDAL_RELATIVE("5A", R.string.pid_pedal_relative,
        "%", 1, 0f, 100f, 1, Group.PEDAL,
        { b -> 100f * b[0] / 255f },
        normal = 0f to 100f,
    ),
    LOAD_ABSOLUTE("43", R.string.pid_load_absolute,
        "%", 2, 0f, 25700f, 1, Group.FUEL_AIR,
        { b -> (100f / 255f) * (b[0] * 256 + b[1]) },
        normal = 0f to 100f,
    ),
    BAROMETRIC("33", R.string.pid_barometric,
        "kPa", 1, 0f, 255f, 0, Group.FUEL_AIR,
        { b -> b[0].toFloat() },
        normal = 90f to 110f,
    ),
    EVAP_PURGE("2E", R.string.pid_evap_purge,
        "%", 1, 0f, 100f, 1, Group.FUEL_AIR,
        { b -> 100f * b[0] / 255f },
    ),
    EVAP_VAPOR_PRESSURE("32", R.string.pid_evap_vapor_pressure,
        "Pa", 2, -8192f, 8191.75f, 2, Group.FUEL_AIR,
        { b -> val v = (b[0] shl 8) or b[1]; val s = if (v >= 0x8000) v - 0x10000 else v; s / 4f },
    ),
    EVAP_ABS_PRESSURE("53", R.string.pid_evap_abs_pressure,
        "kPa", 2, 0f, 327.675f, 2, Group.FUEL_AIR,
        { b -> (b[0] * 256 + b[1]) / 200f },
    ),
    /**
     * PID 54: ضغط نظام التبخير.
     *
     * ⚠️ **غير موثّق (تجريبي):** بعض نسخ المرجع تعطي الصيغة «(256A+B) − 32767» (إزاحة)، بينما
     * يطبّق الكود هنا تفسير «مُوقَّع بالمتمم الثنائي». القيم تختلف كثيراً (الخام 0x7FFF يعطي 0 بالأولى
     * و32767 بالثانية). يبقى تجريبياً ولا يدخل في أي تحليل حتى يُطابَق مع نص SAE J1979 الرسمي.
     */
    EVAP_PRESSURE("54", R.string.pid_evap_pressure,
        "Pa", 2, -32768f, 32767f, 0, Group.FUEL_AIR,
        { b -> val v = (b[0] shl 8) or b[1]; if (v >= 0x8000) (v - 0x10000).toFloat() else v.toFloat() },
        verified = false,
    ),

    /** حجم الوقود المستهلك خلال الجلسة (بتر). */
    FUEL_USED("F2", R.string.pid_fuel_used, "L", 0, 0f, 9999f, 2, Group.FUEL, { 0f }, Dimension.VOLUME, true),
    ;

    /** القياسات المحسوبة محلياً (لا تُقرأ من وحدة التحكم). */
    val isDerived: Boolean get() = derived

    /** يُعتمد هذا الحساس في التحليل والحكم؟ الحساسات غير الموثّقة (تجريبية) لا يُعتمد عليها. */
    val analysisSafe: Boolean get() = verified

    /** هل يظهر هذا الحساس ضمن المجموعة المعطاة؟ (المجموعة الأساسية + الإضافية) */
    fun inGroup(g: Group): Boolean = group == g || g in alsoIn

    /** هل لهذا الـ PID قيمة رقمية تُعرض (بعكس بيانات خام بلا صيغة قياسية)؟ */
    val hasValue: Boolean get() = kind != PidKind.RAW

    /**
     * يقطع بايتات هذا الصف من رد الـ PID ويفكّها.
     *
     * يرجع null إن كانت البيانات ناقصة أو القيمة خارج المدى: قيمة مرفوضة لا تُعرض
     * أبداً كأنها قراءة صالحة. وصفوف [PidKind.RAW] لا قيمة لها إطلاقاً.
     */
    fun decode(data: List<Int>): Float? {
        if (!hasValue) return null
        if (offset + bytes > data.size) return null
        val slice = data.subList(offset, offset + bytes)
        val v = try { calc(slice.toList()) } catch (e: Exception) { return null }
        if (v.isNaN() || v.isInfinite()) return null
        if (v < min || v > max) return null
        return v
    }

    /** هل القيمة داخل المدى الطبيعي المعروف لهذا الحساس؟ null إن لم يكن المدى معروفاً. */
    fun isNormal(v: Float): Boolean? {
        val n = normal ?: return null
        return v >= n.first && v <= n.second
    }

    companion object {
        /** أسماء أنواع الوقود حسب PID 51 (القيمة السداسية العشرية) — المصدر: [FuelType]. */
        val FUEL_TYPE_NAMES = FuelType.NAMES
    }
}
