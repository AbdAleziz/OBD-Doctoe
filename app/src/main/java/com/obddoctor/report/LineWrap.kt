package com.obddoctor.report

/**
 * لفّ النص على أسطر بعرض محدود (لطباعة تقرير PDF على ورق A4).
 *
 * القواعد:
 *  - الفصل عند المسافات أولاً، فتبقى الكلمات (وفيها العربية) كاملة.
 *  - إن تجاوزت كلمة واحدة عرض السطر قُطّعت عند الحرف، فلا يخرج أي شيء عن الصفحة.
 *  - أسطر الفاصل الصريح (سطر جديد) تبقى كما هي.
 *
 * [measure] دالة قياس عرض النص: نمرّر فيها قياس خط الرسم في التطبيق،
 * وقياساً بسيطاً في اختبارات JVM الصرفة (بلا أندرويد).
 */
fun breakIntoLines(text: String, maxWidth: Float, measure: (String) -> Float): List<String> {
    if (text.isEmpty()) return emptyList()
    val lines = ArrayList<String>()
    // كل سطر صريح يُلفّ مستقلاً، وسطر فارغ بينه وبين التالي يبقى سطراً فارغاً
    for (raw in text.split('\n')) {
        lines.addAll(wrapParagraph(raw, maxWidth, measure))
    }
    return lines
}

/** يلفّ فقرة واحدة (نص بلا فواصل أسطر) على أسطر لا يتجاوز عرض أي منها [maxWidth]. */
private fun wrapParagraph(
    paragraph: String,
    maxWidth: Float,
    measure: (String) -> Float,
): List<String> {
    if (paragraph.isEmpty()) return listOf("")
    val lines = ArrayList<String>()
    var line = StringBuilder()
    for (word in paragraph.split(' ')) {
        if (word.isEmpty()) continue
        val candidate = if (line.isEmpty()) word else line.toString() + " " + word
        if (measure(candidate) <= maxWidth) {
            line = StringBuilder(candidate)
            continue
        }
        // السطر امتلأ: نكتبه ثم نبدأ سطراً جديداً
        if (line.isNotEmpty()) {
            lines.add(line.toString())
            line = StringBuilder()
        }
        // كلمة واحدة أعرض من عرض السطر: نقطّعها عند الحرف
        var rest = word
        while (rest.isNotEmpty()) {
            var cut = rest.length
            while (cut > 1 && measure(rest.substring(0, cut)) > maxWidth) cut--
            if (cut == rest.length) {
                // بقية الكلمة تسع في سطر فارغ: نبدأ به سطراً جديداً تكمله الكلمات التالية
                line = StringBuilder(rest)
                break
            }
            lines.add(rest.substring(0, cut))
            rest = rest.substring(cut)
        }
    }
    if (line.isNotEmpty()) lines.add(line.toString())
    return lines
}
