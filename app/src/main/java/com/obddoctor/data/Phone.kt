package com.obddoctor.data

/**
 * تطبيع أرقام الهواتف لمشاركة واتساب.
 *
 * الورشة تكتب الرقم بالشكل المحلي (07XX XXX XXXX) أو بالشكل الدولي
 * (+964 7XX ...)، وواتساب لا يقبل إلا الصيغة الدولية بلا علامة زائد.
 */
object Phone {

    /** رمز دولة العراق. */
    const val IRAQ = "964"

    /**
     * يحوّل رقماً مكتوباً إلى صيغة دولية بلا علامة زائد (9647701234567).
     * يرجع نصاً فارغاً إن لم يكن في الرقم أي رقم.
     */
    fun international(raw: String): String {
        // الأرقام العربية-الهندية (٠١٢) تُحوَّل إلى لاتينية كما في بقية التطبيق
        val sb = StringBuilder()
        for (c in raw) {
            val d = if (Character.isDigit(c)) Character.digit(c, 10) else -1
            if (d >= 0) sb.append(('0'.code + d).toChar())
        }
        var d = sb.toString()
        if (d.isEmpty()) return ""
        // 00 964 ... : رمز الدولة بصيغة الاتصال الدولي
        if (d.startsWith("00")) d = d.removePrefix("00")
        // 9647... : رقم دولي جاهز
        if (d.startsWith(IRAQ) && d.length >= 12) return d
        // 07XX... : رقم محلي عراقي
        if (d.startsWith("0")) return IRAQ + d.removePrefix("0")
        // 7XX XXX XXXX : رقم عراقي بلا الصفر
        if (d.length == 10 && d.startsWith("7")) return IRAQ + d
        return if (d.length >= 7) IRAQ + d else d
    }

    /** رابط الدردشة في واتساب للرقم (wa.me). يرجع null إن لم يكن في الرقم أرقام. */
    fun waLink(raw: String): String? {
        val number = international(raw)
        return if (number.isEmpty()) null else "https://wa.me/" + number
    }

    /**
     * رابط واتساب مع نص جاهز (محادثة أو رسالة).
     *
     * بلا [text] يبقى السلوك مطابقاً تماماً للّرابط القديم (محادثة بلا نص).
     * مع نص: يُرمَّز النص بـ UTF-8 والفواصل «+» تُستبدل بـ «%20» ليبقى
     * الرابط صحيحاً. تُستعمل [java.net.URLEncoder] لا [android.net.Uri]
     * لأن [android.net.Uri] لا تعمل في اختبارات JVM.
     *
     * يرجع null إن كان الرقم بلا أرقام، أو إن تجاوز طول الرابط الحدّ
     * (فيتحوّل مسار الإرسال إلى «مشاركة نص»).
     */
    fun waLink(raw: String, text: String? = null): String? {
        val number = international(raw)
        if (number.isEmpty()) return null
        if (text == null) return "https://wa.me/" + number
        val link = "https://wa.me/" + number + "?text=" + encodeForWa(text)
        return if (link.length > MAX_LINK_LENGTH) null else link
    }

    /** أقصى طول لابط واتساب: الأطول يُرفض ليُرسَل النص بالمشاركة. */
    const val MAX_LINK_LENGTH = 2000

    /** ترميز النص لوضعه في رابط واتساب (UTF-8، بلا «+» كفاصل). */
    fun encodeForWa(text: String): String =
        java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")
}
