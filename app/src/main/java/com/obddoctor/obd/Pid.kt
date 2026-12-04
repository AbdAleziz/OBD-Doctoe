package com.obddoctor.obd

/** تصنيف الحساس لعرضه في الشاشة المناسبة. */
enum class Group(val ar: String) {
    ENGINE("المحرك"), FUEL("الوقود"), ELECTRIC("الكهرباء"), EMISSION("الانبعاثات"), OTHER("أخرى")
}

/**
 * جدول حساسات OBD2 (Mode 01) بمعادلات الحساب الرسمية وحدود المعقولية.
 * أي قيمة خارج min/max تُعتبر بيانات تالفة وتُرفض بدل عرضها.
 *
 * ملاحظة: يجب أن تغطي الحدود أقصى قيمة تنتجها المعادلة نفسها، وإلا رُفضت قراءة صحيحة
 * (مثل تعديل الوقود عند البايت 255 = +99.22%).
 */
enum class Pid(
    val id: String,
    val label: String,
    val unit: String,
    val bytes: Int,
    val min: Float,
    val max: Float,
    val digits: Int,
    val group: Group,
    val calc: (List<Int>) -> Float,
) {
    RPM("0C", "دورات المحرك", "rpm", 2, 0f, 10000f, 0, Group.ENGINE, { b -> (b[0] * 256 + b[1]) / 4f }),
    SPEED("0D", "سرعة السيارة", "km/h", 1, 0f, 255f, 0, Group.ENGINE, { b -> b[0].toFloat() }),
    COOLANT("05", "حرارة المحرك", "°C", 1, -40f, 150f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }),
    LOAD("04", "حمل المحرك", "%", 1, 0f, 100f, 1, Group.ENGINE, { b -> b[0] * 100f / 255f }),
    THROTTLE("11", "وضع الخانق", "%", 1, 0f, 100f, 1, Group.ENGINE, { b -> b[0] * 100f / 255f }),
    CMD_THROTTLE("4C", "الخانق المطلوب", "%", 1, 0f, 100f, 1, Group.ENGINE, { b -> b[0] * 100f / 255f }),
    INTAKE_TEMP("0F", "حرارة الهواء الداخل", "°C", 1, -40f, 150f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }),
    MAF("10", "تدفق الهواء", "g/s", 2, 0f, 655.35f, 2, Group.ENGINE, { b -> (b[0] * 256 + b[1]) / 100f }),
    MAP("0B", "ضغط مانيفولد الهواء", "kPa", 1, 0f, 255f, 0, Group.ENGINE, { b -> b[0].toFloat() }),
    TIMING("0E", "توقيت الشرارة", "°", 1, -64f, 64f, 1, Group.ENGINE, { b -> b[0] / 2f - 64f }),
    RUNTIME("1F", "زمن تشغيل المحرك", "s", 2, 0f, 65535f, 0, Group.ENGINE, { b -> (b[0] * 256 + b[1]).toFloat() }),
    VOLTS("42", "جهد وحدة التحكم", "V", 2, 0f, 16f, 2, Group.ELECTRIC, { b -> (b[0] * 256 + b[1]) / 1000f }),
    AMBIENT("46", "درجة حرارة الجو", "°C", 1, -40f, 100f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }),
    FUEL_LEVEL("2F", "مستوى الوقود", "%", 1, 0f, 100f, 1, Group.FUEL, { b -> b[0] * 100f / 255f }),
    SHORT_TRIM("06", "تعديل الوقود قصير المدى", "%", 1, -100f, 99.25f, 1, Group.FUEL, { b -> (b[0] - 128) * 100f / 128f }),
    LONG_TRIM("07", "تعديل الوقود طويل المدى", "%", 1, -100f, 99.25f, 1, Group.FUEL, { b -> (b[0] - 128) * 100f / 128f }),
    FUEL_PRESSURE("0A", "ضغط الوقود", "kPa", 1, 0f, 765f, 0, Group.FUEL, { b -> b[0] * 3f }),
    OIL_TEMP("5C", "حرارة زيت المحرك", "°C", 1, -40f, 210f, 1, Group.ENGINE, { b -> (b[0] - 40).toFloat() }),
    ECONOMY("5E", "معدل استهلاك الوقود", "L/h", 2, 0f, 3276.75f, 2, Group.FUEL, { b -> (b[0] * 256 + b[1]) / 20f }),
    DIST_MIL("21", "مسافة مع لمبة المحرك", "km", 2, 0f, 65535f, 0, Group.OTHER, { b -> (b[0] * 256 + b[1]).toFloat() }),
    DIST_CLEAR("31", "مسافة منذ تصفير الأكواد", "km", 2, 0f, 65535f, 0, Group.OTHER, { b -> (b[0] * 256 + b[1]).toFloat() }),
    WARMUPS("30", "عدد مرات التسخين منذ تصفير الأكواد", "", 1, 0f, 255f, 0, Group.OTHER, { b -> b[0].toFloat() }),
    MIL_TIME("4D", "زمن تشغيل لمبة المحرك", "min", 2, 0f, 65535f, 0, Group.OTHER, { b -> (b[0] * 256 + b[1]).toFloat() }),
    RUNTIME_CLEAR("4E", "زمن التشغيل منذ تصفير الأكواد", "min", 2, 0f, 65535f, 0, Group.OTHER, { b -> (b[0] * 256 + b[1]).toFloat() }),
}
