package com.obddoctor

import java.io.File

/**
 * قراءة نصوص الموارد داخل اختبارات JVM.
 *
 * في اختبار JVM لا يمكن استدعاء [android.content.Context.getString]
 * (أندرويد غير موجود)، ولا تُقرأ الموارد تلقائياً. فنقرأ ملفات الموارد
 * مباشرة من القرص: مجلد الوحدة هو مجلد العمل للاختبارات، فإن لم نجد
 * الملف نبحث في المجلدات الأعلى.
 */
object TestStrings {

    /** يقرأ خريطة اسم المورد ← نصه من ملف strings.xml. */
    fun load(folder: String): Map<String, String> {
        val f = file("src/main/res/$folder/strings.xml") ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        val re = Regex("<string name=\"([^\"]+)\">(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
        re.findAll(f.readText(Charsets.UTF_8)).forEach { m ->
            out[m.groupValues[1]] = m.groupValues[2]
        }
        return out
    }

    /** معرّف المورد ← اسمه (بالانعكاس على حقول R المولَّدة). */
    fun names(): Map<Int, String> = runCatching {
        val cls = Class.forName("com.obddoctor.R\$string")
        cls.fields
            .mapNotNull { f -> runCatching<Pair<Int, String>> { f.getInt(null) to f.name }.getOrNull() }
            .filter { it.first != 0 }
            .toMap()
    }.getOrDefault(emptyMap())

    /** يبحث عن ملف بالمسار النسبي من مجلد العمل صعوداً. */
    fun file(relative: String): File? {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        var hops = 0
        while (dir != null && hops < 6) {
            val f = File(dir, relative)
            if (f.exists()) return f
            dir = dir.parentFile
            hops++
        }
        return null
    }
}
