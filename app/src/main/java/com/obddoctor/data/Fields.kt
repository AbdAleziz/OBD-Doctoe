package com.obddoctor.data

/**
 * تنظيف النصوص التي يكتبها المستخدم (اسم زبون، هاتف، ملاحظات) قبل حفظها أو طباعتها في التقرير.
 *
 * الغرض: حدّ أقصى للطول، وحذف محارف التحكم (لا تُرسم في PDF وقد تكسر الملفات النصية)،
 * وتحويل الأرقام العربية-الهندية (٠١٢) إلى لاتينية كي يبقى الرقم قابلاً للاتصال والبحث.
 */
object Fields {
    const val MAX_NAME = 60
    const val MAX_PHONE = 16
    const val MAX_ADDRESS = 120
    const val MAX_NOTES = 2000

    /** رقم اللوحة: أرقام وحروف قصيرة. */
    const val MAX_PLATE = 16

    /** سطر واحد: بلا فواصل أسطر ولا محارف تحكم. */
    fun line(s: String?, max: Int): String =
        s.orEmpty()
            .filter { it >= ' ' && it != '\u007F' }
            .trim()
            .take(max)

    /** نص متعدد الأسطر: يبقي \n ويحذف بقية محارف التحكم. */
    fun multiline(s: String?, max: Int): String =
        s.orEmpty()
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .filter { it == '\n' || (it >= ' ' && it != '\u007F') }
            .trim()
            .take(max)

    /** رقم هاتف: أرقام لاتينية وعلامة + في البداية فقط، وما عداها يُحذف. */
    fun phone(s: String?): String {
        val out = StringBuilder()
        for (c in s.orEmpty()) {
            val d = if (Character.isDigit(c)) Character.digit(c, 10) else -1
            when {
                d >= 0 -> out.append(('0'.code + d).toChar())
                c == '+' && out.isEmpty() -> out.append('+')
            }
            if (out.length >= MAX_PHONE) break
        }
        return out.toString()
    }
}
