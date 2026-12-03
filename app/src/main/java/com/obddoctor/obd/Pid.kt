package com.obddoctor.obd

enum class Pid(
    val id: String,
    val label: String,
    val unit: String,
    val bytes: Int,
    val min: Float,
    val max: Float,
    val calc: (List<Int>) -> Float,
) {
    RPM("0C", "دورات المحرك", "rpm", 2, 0f, 8000f, { b -> (b[0] * 256 + b[1]) / 4f }),
    SPEED("0D", "السرعة", "km/h", 1, 0f, 240f, { b -> b[0].toFloat() }),
    COOLANT("05", "حرارة التبريد", "°C", 1, -40f, 130f, { b -> b[0] - 40f }),
    LOAD("04", "حمل المحرك", "%", 1, 0f, 100f, { b -> b[0] * 100f / 255f }),
    THROTTLE("11", "الخانق", "%", 1, 0f, 100f, { b -> b[0] * 100f / 255f }),
    INTAKE("0F", "حرارة الهواء الداخل", "°C", 1, -40f, 100f, { b -> b[0] - 40f }),
    MAF("10", "تدفق الهواء MAF", "g/s", 2, 0f, 300f, { b -> (b[0] * 256 + b[1]) / 100f }),
    VOLTS("42", "جهد النظام", "V", 2, 0f, 16f, { b -> (b[0] * 256 + b[1]) / 1000f }),
}
