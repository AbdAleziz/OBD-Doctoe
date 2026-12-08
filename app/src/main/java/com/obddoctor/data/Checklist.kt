package com.obddoctor.data

import com.obddoctor.R

/**
 * قوائم الفحص التي يملؤها الفني: «قبل البيع» و«فحص ما بعد الإصلاح».
 *
 * قوالب التطبيق قابلة للتعديل من قبل الورشة (إضافة/حذف/ترتيب)، فالبنود
 * تُحفظ في المتجر لا في الشيفرة.
 */
enum class ChecklistTemplate(val key: String, val titleRes: Int) {
    PRE_SALE("pre_sale", R.string.chk_pre_sale),
    POST_REPAIR("post_repair", R.string.chk_post_repair);

    companion object {
        fun of(k: String?): ChecklistTemplate = entries.firstOrNull { it.key == k } ?: POST_REPAIR
    }
}

/** نتيجة بند واحد: سليم، غير سليم، أو لا ينطبق على هذه السيارة. */
enum class ChecklistStatus(val key: String, val mark: String) {
    OK("ok", "✔"),
    NOT_OK("not_ok", "✘"),
    NA("na", "–");

    companion object {
        fun of(k: String?): ChecklistStatus = entries.firstOrNull { it.key == k } ?: OK
    }
}

/** بند واحد في قالب القائمة: نصّه قابل للتعديل من قبل الورشة. */
data class ChecklistItem(
    val id: String,
    val text: String,
    val order: Int = 0,
)

/** نتيجة بند واحد في تشغيل معيّن. */
data class ChecklistEntry(
    val itemId: String,
    val status: ChecklistStatus,
    val note: String = "",
)

/**
 * تشغيل قائمة كاملة: سيارة + قالب + نتائج البنود + وقت الفحص.
 * يُحفظ لكل سيارة ولكل أمر عمل (قد تتكرر لكل قالب).
 */
data class ChecklistRun(
    val id: String,
    val vin: String,
    val template: ChecklistTemplate,
    val timestamp: Long,
    val entries: List<ChecklistEntry> = emptyList(),
    val techName: String = "",
) {
    /** حالة بند معيّن، أو null إن لم يُجيب عنه. */
    fun statusOf(itemId: String): ChecklistStatus? =
        entries.firstOrNull { it.itemId == itemId }?.status

    /** ملاحظة الفني على بند معيّن. */
    fun noteOf(itemId: String): String =
        entries.firstOrNull { it.itemId == itemId }?.note.orEmpty()

    /** عدد البنود غير السليمة (تُبرز في التقرير بالتحذير). */
    val notOkCount: Int get() = entries.count { it.status == ChecklistStatus.NOT_OK }

    /** عدد البنود المُجابة عنها. */
    val answered: Int get() = entries.size

    /** عدد البنود السليمة. */
    val okCount: Int get() = entries.count { it.status == ChecklistStatus.OK }
}
