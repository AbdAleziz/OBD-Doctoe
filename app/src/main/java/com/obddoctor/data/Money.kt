package com.obddoctor.data

/**
 * عملة المستندات: الدينار العراقي (بلا كسور) والدولار (منزلتان).
 *
 * عدد المنازل معرّف في مكان واحد فيُستعمل في التحقق من الإدخال والتنسيق
 * والعرض، فلا تختلف العملة بين الشاشة والملف والتقرير.
 */
enum class Currency(val key: String, val decimals: Int) {
    /** الدينار العراقي: بلا كسور. */
    IQD("iqd", 0),

    /** الدولار الأمريكي: منزلتان. */
    USD("usd", 2);

    companion object {
        /** العملة الافتراضية للورشات: الدينار العراقي. */
        val DEFAULT = IQD

        /** يقرأ عملة من مفتاحها النصي (والمجهول يقع على الافتراضي). */
        fun of(key: String?): Currency =
            entries.firstOrNull { it.key.equals(key?.trim(), ignoreCase = true) } ?: DEFAULT
    }
}

/** سبب رفض مبلغ مُدخل. */
enum class MoneyError {
    /** الإدخال فارغ. */
    EMPTY,

    /** فيه محرف غير رقمي. */
    NOT_A_NUMBER,

    /** قيمة سالبة. */
    NEGATIVE,

    /** كسور أكثر من منازل العملة. */
    TOO_MANY_DECIMALS,

    /** القيمة أكبر من السقف المسموح. */
    TOO_LARGE,
}

/** نتيجة تحليل مبلغ مُدخل. */
sealed class MoneyParse {

    /** مبلغ صالح (بالأصغر وحدة للعملة). */
    class Ok(val amount: Long) : MoneyParse()

    /** مبلغ مرفوض مع سبب ظاهر للمستخدم. */
    class Invalid(val error: MoneyError) : MoneyParse()
}

/**
 * قراءة المبالغ وكتابتها.
 *
 * كل المبالغ [Long] بأصغر وحدة للعملة (دينار واحد، أو سنت واحد للدولار)،
 * ولا تُستعمل فيها [Float] ولا [Double] أبداً.
 */
object Money {

    /** أقصى سعر للوحدة (بأصغر وحدة للعملة). */
    const val MAX_UNIT_PRICE = 999_999_999_999L

    /** أقصى إجمالي مستند (بأصغر وحدة للعملة). */
    const val MAX_TOTAL = 99_999_999_999_999L

    /** أقصى كمية في بند واحد. */
    const val MAX_QTY = 999

    /** عوامل 10^0 و10^1 و10^2 (عدد المنازل). */
    private val POW10 = longArrayOf(1L, 10L, 100L)

    /**
     * يحلّل مبلغاً مكتوباً إلى [Long] (بأصغر وحدة للعملة).
     *
     * يقبل الأرقام العربية-الهندية وفواصل الآلاف (\`,\` و\`٬\`) والفاصلة العشرية
     * (\`.\` أو \`٫\`)، ويرفض الفراغ والسالب والكسور الزائدة عن منازل العملة.
     * الإدخال غير الصالح لا يتحول إلى صفر أبداً: يُرجَع سبب الرفض.
     */
    fun parse(input: String?, currency: Currency): MoneyParse {
        var raw = input?.trim().orEmpty()
        if (raw.isEmpty()) return MoneyParse.Invalid(MoneyError.EMPTY)
        if (raw.startsWith("-")) return MoneyParse.Invalid(MoneyError.NEGATIVE)
        if (raw.startsWith("+")) raw = raw.substring(1).trim()

        val sb = StringBuilder()
        var dots = 0
        for (c in raw) {
            if (c == ',' || c == '٬' || c == ' ') continue // فاصل آلاف
            val digit = Character.digit(c, 10)
            if (digit >= 0) {
                sb.append(('0'.code + digit).toChar())
                continue
            }
            if (c == '.' || c == '٫') {
                dots++
                if (dots > 1) return MoneyParse.Invalid(MoneyError.NOT_A_NUMBER)
                sb.append('.')
                continue
            }
            return MoneyParse.Invalid(MoneyError.NOT_A_NUMBER)
        }

        val text = sb.toString()
        if (text.isEmpty() || text == ".") return MoneyParse.Invalid(MoneyError.NOT_A_NUMBER)
        val parts = text.split('.')
        val intPart = parts[0].ifEmpty { "0" }
        val fracPart = if (parts.size > 1) parts[1] else ""
        if (fracPart.length > currency.decimals) return MoneyParse.Invalid(MoneyError.TOO_MANY_DECIMALS)
        if (intPart.length > 18) return MoneyParse.Invalid(MoneyError.TOO_LARGE)

        val factor = POW10[currency.decimals]
        val fracValue = if (fracPart.isEmpty()) 0L else fracPart.padEnd(currency.decimals, '0').toLong()
        val intValue = intPart.toLongOrNull() ?: return MoneyParse.Invalid(MoneyError.NOT_A_NUMBER)
        val amount = runCatching { Math.addExact(Math.multiplyExact(intValue, factor), fracValue) }
            .getOrNull() ?: return MoneyParse.Invalid(MoneyError.TOO_LARGE)
        if (amount > MAX_UNIT_PRICE) return MoneyParse.Invalid(MoneyError.TOO_LARGE)
        return MoneyParse.Ok(amount)
    }

    /** يعرض المبلغ بنصّ لاتيني (فاصل آلاف وفاصلة عشرية نقطية). */
    fun format(amount: Long, currency: Currency): String {
        val factor = POW10[currency.decimals]
        val negative = amount < 0
        val value = if (negative) -amount else amount
        val whole = value / factor
        val frac = value % factor
        val sb = StringBuilder()
        if (negative) sb.append('-')
        sb.append(group(whole))
        if (currency.decimals > 0) {
            sb.append('.')
            sb.append(frac.toString().padStart(currency.decimals, '0'))
        }
        return sb.toString()
    }

    /** يعرض المبلغ بلا فاصل آلاف (للحقول القصيرة). */
    fun formatPlain(amount: Long, currency: Currency): String {
        val factor = POW10[currency.decimals]
        val negative = amount < 0
        val value = if (negative) -amount else amount
        val sb = StringBuilder()
        if (negative) sb.append('-')
        sb.append(value / factor)
        if (currency.decimals > 0) {
            sb.append('.')
            sb.append((value % factor).toString().padStart(currency.decimals, '0'))
        }
        return sb.toString()
    }

    /** يجمع فاصل الآلاف بين المجموعات الثلاث. */
    private fun group(value: Long): String {
        val s = value.toString()
        if (s.length <= 3) return s
        val sb = StringBuilder()
        val first = s.length % 3
        var i = 0
        if (first > 0) {
            sb.append(s, 0, first)
            i = first
        }
        while (i < s.length) {
            if (sb.isNotEmpty()) sb.append(',')
            sb.append(s, i, i + 3)
            i += 3
        }
        return sb.toString()
    }
}
