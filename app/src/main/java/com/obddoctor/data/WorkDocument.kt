package com.obddoctor.data

/** نوع المستند: عرض سعر أو فاتورة. */
enum class WorkDocType(val key: String) {
    QUOTE("quote"),
    INVOICE("invoice");

    companion object {
        fun of(k: String?): WorkDocType = entries.firstOrNull { it.key == k } ?: QUOTE
    }
}

/**
 * حالة المستند.
 *
 * عرض السعر: DRAFT ← ISSUED ← (ACCEPTED | REJECTED)، وله VOID.
 * الفاتورة: DRAFT ← ISSUED ← PAID، ولها VOID.
 */
enum class WorkDocStatus(val key: String) {
    DRAFT("draft"),
    ISSUED("issued"),
    ACCEPTED("accepted"),
    REJECTED("rejected"),
    PAID("paid"),
    VOID("void");

    companion object {
        fun of(k: String?): WorkDocStatus = entries.firstOrNull { it.key == k } ?: DRAFT
    }
}

/** نوع بند داخل الشغلة: قطعة أو أجرة. */
enum class LineKind(val key: String) {
    PART("part"),
    LABOR("labor");

    companion object {
        fun of(k: String?): LineKind = entries.firstOrNull { it.key == k } ?: PART
    }
}

/** بند واحد داخل الشغلة: نوعه ووصفه وكميته وسعر الوحدة (بأصغر وحدة للعملة). */
data class WorkLine(
    val id: String,
    val kind: LineKind,
    val description: String,
    val qty: Int,
    val unitPrice: Long,
)

/**
 * «الشغلة»: عنوانها وأكوادها المرتبطة وبنودها.
 *
 * الأكواد **مرجعية فقط**: لا اقتراح أسعار ولا ربط تلقائي بقطع.
 */
data class WorkItem(
    val id: String,
    val title: String,
    val codes: List<String>,
    val lines: List<WorkLine>,
)

/**
 * مستند ورشة: عرض سعر أو فاتورة.
 *
 * **لقطة الزبون:** عند الإصدار تُنسخ بيانات الزبون والسيارة داخل المستند،
 * فتعديل ملف الزبون لاحقاً لا يغيّر مستنداً صادراً.
 * المستند الصادر ثابت: لا تعديل في البنود والمبالغ، ولا يتغيّر إلا هو الحالة.
 */
data class WorkDocument(
    val id: String,
    val type: WorkDocType,
    val status: WorkDocStatus,
    /** رقم تسلسلي (عند الإصدار فقط؛ المسودة بلا رقم). */
    val number: String?,
    val vin: String,
    /** وقت الإصدار بالميلي ثانية. */
    val issuedAt: Long?,
    /** لقطة اسم الزبون. */
    val customerName: String,
    /** لقطة هاتف الزبون. */
    val customerPhone: String,
    /** لقطة رقم اللوحة. */
    val plate: String,
    /** لقطة وصف السيارة. */
    val vehicleTitle: String,
    /** لقطة المسافة بالكيلومتر. */
    val mileageKm: Long,
    /** العملة (تُنسخ من إعدادات الورشة عند الإنشاء). */
    val currency: Currency,
    val items: List<WorkItem>,
    /** الخصم: مبلغ ثابت واحد (0 ≤ discount ≤ المجموع الفرعي). */
    val discount: Long,
    val notes: String,
    /** مدة صلاحية عرض السعر بالأيام (بلا قيمة افتراضية). */
    val validDays: Int?,
    /** عرض السعر الذي تحوّل منه هذا المستند (إن كان تحويلاً). */
    val sourceQuoteId: String?,
    /** وقت الدفع (للفاتورة المدفوعة). */
    val paidAt: Long?,
    /** وقت الإلغاء. */
    val voidedAt: Long?,
    /** سبب الإلغاء. */
    val voidReason: String,
)

/** حدود ثابتة (مسمّاة) لبيانات المستند: تجاوزها خطأ ظاهر لا قصّ صامت. */
object WorkDocLimits {

    /** أقصى عدد شغلات في المستند. */
    const val MAX_ITEMS = 30

    /** أقصى عدد بنود في الشغلة الواحدة. */
    const val MAX_LINES_PER_ITEM = 30

    /** أقصى كمية في البند (عدد صحيح من 1 إلى هذه القيمة). */
    const val MAX_QTY = 999

    /** أقصى طول عنوان الشغلة. */
    const val TITLE_MAX = 80

    /** أقصى طول وصف البند. */
    const val DESCRIPTION_MAX = 120

    /** أقصى طول الملاحظات. */
    const val NOTES_MAX = 500

    /** أقصى عدد أكواد مرتبطة بالشغلة الواحدة. */
    const val MAX_CODES_PER_ITEM = 6

    /** أقصى مدة صلاحية عرض السعر بالأيام. */
    const val MAX_VALID_DAYS = 365
}
