package com.obddoctor.obd

enum class Severity(val ar: String) { LOW("منخفضة"), MEDIUM("متوسطة"), HIGH("عالية") }

data class DtcInfo(val title: String, val severity: Severity, val advice: String)

/** قاعدة مصغرة للأكواد الشائعة. الخطوة التالية: استبدالها بملف JSON كامل داخل assets. */
object DtcDb {
    private val db: Map<String, DtcInfo> = buildMap {
        put("P0300", DtcInfo("احتراق عشوائي في عدة اسطوانات", Severity.HIGH,
            "خفف السرعة وافحص البواجي والكويلات. الاستمرار قد يتلف الكتلايزر."))
        for (n in 1..4) put("P030$n", DtcInfo("عدم احتراق في الاسطوانة $n", Severity.HIGH,
            "بدّل مكان البوجي والكويل مع اسطوانة ثانية وشوف هل العطل ينتقل."))
        put("P0171", DtcInfo("خليط فقير (بنك 1)", Severity.MEDIUM,
            "افحص تسريب هواء، حساس MAF، وضغط الوقود."))
        put("P0172", DtcInfo("خليط غني (بنك 1)", Severity.MEDIUM,
            "افحص الرشاشات وحساس الأوكسجين وفلتر الهواء."))
        put("P0101", DtcInfo("قراءة حساس MAF خارج النطاق", Severity.MEDIUM,
            "نظّف الحساس وافحص فلتر الهواء وأي تسريب بعده."))
        put("P0113", DtcInfo("حساس حرارة الهواء الداخل: جهد عالي", Severity.LOW,
            "افحص الفيش والسلك. تأثيره على الأداء بسيط."))
        put("P0117", DtcInfo("حساس حرارة التبريد: جهد منخفض", Severity.MEDIUM,
            "افحص الحساس وفيشته. قد يؤثر على مروحة التبريد والخليط."))
        put("P0128", DtcInfo("حرارة المحرك أقل من المطلوب", Severity.LOW,
            "غالباً الثرموستات عالق مفتوح. بدّله."))
        put("P0335", DtcInfo("حساس عمود الكرنك: عطل بالدائرة", Severity.HIGH,
            "قد ينطفئ المحرك أو لا يشتغل. افحص الحساس والسلك."))
        put("P0340", DtcInfo("حساس عمود الكامات: عطل بالدائرة", Severity.HIGH,
            "افحص الحساس والسلك وتوقيت الكامات."))
        put("P0420", DtcInfo("كفاءة الكتلايزر منخفضة (بنك 1)", Severity.MEDIUM,
            "افحص حساس الأوكسجين الخلفي أولاً ثم الكتلايزر. تقدر تسوق وتعالجه قريباً."))
        put("P0442", DtcInfo("تسريب صغير في نظام التبخير", Severity.LOW,
            "تأكد من إحكام غطاء خزان الوقود."))
        put("P0455", DtcInfo("تسريب كبير في نظام التبخير", Severity.LOW,
            "افحص غطاء الخزان وخراطيم التبخير."))
        put("P0500", DtcInfo("عطل حساس سرعة السيارة", Severity.MEDIUM,
            "افحص الحساس والسلك. قد يتعطل العداد وناقل الحركة."))
        put("P0562", DtcInfo("جهد النظام منخفض", Severity.MEDIUM,
            "افحص البطارية والدينمو (الشاحن)."))
        put("P0700", DtcInfo("عطل في نظام ناقل الحركة", Severity.HIGH,
            "اقرأ أكواد الجير بجهاز يدعم ناقل الحركة وافحص الزيت."))
    }

    fun find(code: String): DtcInfo? = db[code]
}
