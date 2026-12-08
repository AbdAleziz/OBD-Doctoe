package com.obddoctor.data

/**
 * حساب مبالغ المستند.
 *
 * كل المبالغ [Long] بأصغر وحدة للعملة، وكل جمع أو ضرب يمرّ بفحص التجاوز
 * ([Math.addExact] / [Math.multiplyExact]): فلا يُقصّ مبلغ بصمت ولا يتحول
 * إلى صفر، بل يرجع null ليرفضه التطبيق برسالة ظاهرة.
 */
object DocumentMath {

    /**
     * إجمالي بند واحد: الكمية × سعر الوحدة.
     *
     * يرجع null إن تجاوزت الكمية أو السعر سقفاهما، أو إن تجاوز حاصل
     * الضرب سقف الإجمالي: فلا يُكتب مبلغ خاطئ ولا يُقصّ بصمت.
     */
    fun lineTotal(line: WorkLine): Long? {
        if (line.qty < 1 || line.qty > WorkDocLimits.MAX_QTY) return null
        if (line.unitPrice < 0L || line.unitPrice > Money.MAX_UNIT_PRICE) return null
        val product = runCatching {
            Math.multiplyExact(line.qty.toLong(), line.unitPrice)
        }.getOrNull() ?: return null
        if (product > Money.MAX_TOTAL) return null
        return product
    }

    /** مجموع بنود الشغلة. */
    fun itemTotal(item: WorkItem): Long? {
        var sum = 0L
        for (line in item.lines) {
            val t = lineTotal(line) ?: return null
            sum = runCatching { Math.addExact(sum, t) }.getOrNull() ?: return null
        }
        return sum
    }

    /** المجموع الفرعي: مجموع شغلات المستند. */
    fun subtotal(doc: WorkDocument): Long? {
        var sum = 0L
        for (item in doc.items) {
            val t = itemTotal(item) ?: return null
            sum = runCatching { Math.addExact(sum, t) }.getOrNull() ?: return null
            if (sum > Money.MAX_TOTAL) return null
        }
        return sum
    }

    /** الإجمالي: المجموع الفرعي ناقص الخصم. */
    fun total(doc: WorkDocument): Long? {
        val sub = subtotal(doc) ?: return null
        val value = runCatching { Math.subtractExact(sub, doc.discount) }.getOrNull() ?: return null
        if (value < 0L || value > Money.MAX_TOTAL) return null
        return value
    }

    /** هل الخصم مبلغ ثابت صالح (0 ≤ الخصم ≤ المجموع الفرعي)؟ */
    fun discountValid(doc: WorkDocument): Boolean {
        if (doc.discount < 0L) return false
        val sub = subtotal(doc) ?: return false
        return doc.discount <= sub
    }

    /**
     * هل المستند صالح للإصدار؟
     *
     * الشغلة بلا بنود أو بند بلا وصف أو كمية خارج المدى تُرفض: لا يُصدر
     * مستند ناقص.
     */
    fun isValid(doc: WorkDocument): Boolean {
        if (doc.items.isEmpty()) return false
        if (doc.items.size > WorkDocLimits.MAX_ITEMS) return false
        if (!discountValid(doc)) return false
        for (item in doc.items) {
            if (item.title.isBlank()) return false
            if (item.codes.size > WorkDocLimits.MAX_CODES_PER_ITEM) return false
            if (item.lines.isEmpty()) return false
            if (item.lines.size > WorkDocLimits.MAX_LINES_PER_ITEM) return false
            for (line in item.lines) {
                if (line.description.isBlank()) return false
                if (line.qty < 1 || line.qty > WorkDocLimits.MAX_QTY) return false
                if (line.unitPrice < 0L || line.unitPrice > Money.MAX_UNIT_PRICE) return false
            }
        }
        return true
    }
}

/**
 * ترقيم المستندات.
 *
 * الرقم تسلسلي يُمنح **عند الإصدار فقط** (المسودة بلا رقم):
 * `Q-2026-0001` للعروض و`INV-2026-0001` للفواتير، والسنة من تاريخ الإصدار.
 * الرقم التالي = أكبر رقم موجود لنفس النوع والسنة (بما فيه الملغى) + 1،
 * فلا يُعاد استعمال رقم ولا يُعدَّل.
 */
object DocumentNumbering {

    /** بادئة رقم عرض السعر. */
    const val QUOTE_PREFIX = "Q"

    /** بادئة رقم الفاتورة. */
    const val INVOICE_PREFIX = "INV"

    /** عدد خانات التسلسل (تزيد إن تجاوز العدد 9999). */
    const val SEQ_DIGITS = 4

    private val quotePattern = Regex("^" + QUOTE_PREFIX + "-(\\d{4})-(\\d{4,})$")
    private val invoicePattern = Regex("^" + INVOICE_PREFIX + "-(\\d{4})-(\\d{4,})$")

    /** الرقم التالي لنوع وسنة معيّنين. */
    fun nextNumber(existing: List<WorkDocument>, type: WorkDocType, year: Int): String {
        val prefix = if (type == WorkDocType.QUOTE) QUOTE_PREFIX else INVOICE_PREFIX
        val pattern = if (type == WorkDocType.QUOTE) quotePattern else invoicePattern
        var max = 0
        existing.forEach { doc ->
            val m = pattern.matchEntire(doc.number ?: "") ?: return@forEach
            val docYear = m.groupValues[1].toIntOrNull() ?: return@forEach
            if (docYear != year) return@forEach
            val seq = m.groupValues[2].toIntOrNull() ?: return@forEach
            if (seq > max) max = seq
        }
        return prefix + "-" + year + "-" + (max + 1).toString().padStart(SEQ_DIGITS, '0')
    }

    /**
     * أرقام مكرّرة في القائمة (تظهر بعد دمج نسخة من جهاز آخر).
     *
     * المستندان المكرّران يُبقيان كما هما: لا يُعاد ترقيم مستند صادر.
     */
    fun duplicateNumbers(existing: List<WorkDocument>): Set<String> {
        val counts = HashMap<String, Int>()
        existing.forEach { doc ->
            val n = doc.number?.takeIf { it.isNotBlank() } ?: return@forEach
            counts[n] = (counts[n] ?: 0) + 1
        }
        return counts.filterValues { it > 1 }.keys
    }
}

/**
 * قواعد المستند: من يُسمح له بالتعديل والإصدار والإلغاء.
 *
 * المستند الصادر ثابت: لا تعديل في البنود والمبالغ، والتصحيح = إلغاء بسبب
 * ثم مستند جديد. ولا يُحذف مستند صادر أبداً.
 */
object DocumentRules {

    /** المسودة وحدها قابلة للتعديل. */
    fun canEdit(doc: WorkDocument): Boolean = doc.status == WorkDocStatus.DRAFT

    /** المسودة وحدها قابلة للحذف. */
    fun canDelete(doc: WorkDocument): Boolean = doc.status == WorkDocStatus.DRAFT

    /** الإصدار: من مسودة سليمة (بشروط [DocumentMath.isValid]). */
    fun canIssue(doc: WorkDocument): Boolean =
        doc.status == WorkDocStatus.DRAFT && DocumentMath.isValid(doc)

    /** قبول عرض السعر. */
    fun canAccept(doc: WorkDocument): Boolean =
        doc.type == WorkDocType.QUOTE && doc.status == WorkDocStatus.ISSUED

    /** رفض عرض السعر. */
    fun canReject(doc: WorkDocument): Boolean =
        doc.type == WorkDocType.QUOTE && doc.status == WorkDocStatus.ISSUED

    /** تسجيل دفع الفاتورة. */
    fun canMarkPaid(doc: WorkDocument): Boolean =
        doc.type == WorkDocType.INVOICE && doc.status == WorkDocStatus.ISSUED

    /** الإلغاء بسبب: متاح للمستند الصادر (لا للمسودة ولا للملغى). */
    fun canVoid(doc: WorkDocument): Boolean = when (doc.status) {
        WorkDocStatus.ISSUED, WorkDocStatus.ACCEPTED, WorkDocStatus.REJECTED, WorkDocStatus.PAID -> true
        else -> false
    }

    /** تحويل عرض سعر مقبول إلى فاتورة مسودة. */
    fun canConvertToInvoice(doc: WorkDocument): Boolean =
        doc.type == WorkDocType.QUOTE && doc.status == WorkDocStatus.ACCEPTED

    /** هل يُبنى PDF لهذا المستند؟ لا PDF لمسودة ولا لمستند ملغى. */
    fun pdfAllowed(doc: WorkDocument): Boolean = when (doc.status) {
        WorkDocStatus.ISSUED, WorkDocStatus.ACCEPTED, WorkDocStatus.REJECTED, WorkDocStatus.PAID -> true
        else -> false
    }
}

/**
 * اسم ملف آمن من رقم المستند.
 *
 * بلا اسم زبون ولا هاتف: الرقم فقط. وكل محرف غير آمن يُستبدل بشرطة
 * سفلية، فلا يخرج الملف عن مجلد التقارير ولا يُفسَّر كمسار.
 *
 * والنقطتان المتتاليتان تُحيَّدان أيضاً: فلا يبقى في الاسم «..» الذي قد
 * يُقرأ كرجوع إلى مجلد أعلى.
 */
fun safeDocFileName(number: String): String {
    val cleaned = number.trim()
        .replace(Regex("[^A-Za-z0-9._-]"), "_")
        .replace(Regex("\\.{2,}"), "_")
        .trim('.', '_')
    return if (cleaned.isBlank()) "document" else cleaned
}

/**
 * صيغة كود العطل في المستند.
 *
 * الكود **مرجعي فقط**: لا ربط تلقائي بقطعة ولا اقتراح سعر.
 */
object DtcCodes {

    /** حرف النظام (P/B/C/U) + أربعة محارف ست عشرية. */
    private val PATTERN = Regex("^[PBCU][0-9A-F]{4}$")

    /** هل الصيغة صحيحة (بعد التحويل إلى أحرف كبيرة)؟ */
    fun isValid(code: String): Boolean = PATTERN.matches(code.trim().uppercase())

    /** الكود بصيغته القياسية، أو null إن كان غير صالح. */
    fun normalize(code: String): String? {
        val c = code.trim().uppercase()
        return if (PATTERN.matches(c)) c else null
    }
}
