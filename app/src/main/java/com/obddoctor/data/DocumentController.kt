package com.obddoctor.data

import java.time.Instant
import java.time.ZoneId

/**
 * عمليات المستندات: إصدار، تغيير حالة، إلغاء، حذف، تحويل.
 *
 * كل عملية ترجع المستند الجديد أو null إن رُفضت (قاعدة غير مسموحة، خصم
 * غير صالح، سبب إلغاء فارغ...). لا تُحفظ حالة غير مسموحة، ولا يُبلع خطأ
 * كأنه نجاح.
 */
class DocumentController(
    private val store: WorkDocumentStore,
    private val vehicles: VehicleStore? = null,
) {

    /** يحفظ مسودة (المستند الصادر لا يُعدَّل). */
    fun saveDraft(doc: WorkDocument): WorkDocument? {
        if (!DocumentRules.canEdit(doc)) return null
        store.save(doc)
        return doc
    }

    /**
     * يصدر مستنداً: يمنعه رقماً تسلسلياً وتاريخ إصدار، ويلتقط لقطة الزبون
     * والسيارة (فلا يغيّر تعديل ملف الزبون مستنداً صادراً).
     */
    fun issue(doc: WorkDocument, now: Long, zone: ZoneId): WorkDocument? {
        if (!DocumentRules.canIssue(doc)) return null
        val year = Instant.ofEpochMilli(now).atZone(zone).year
        val number = DocumentNumbering.nextNumber(store.list(), doc.type, year)
        val vehicle = vehicles?.find(doc.vin)
        val issued = doc.copy(
            status = WorkDocStatus.ISSUED,
            number = number,
            issuedAt = now,
            customerName = doc.customerName.ifBlank { vehicle?.customerName.orEmpty() },
            customerPhone = doc.customerPhone.ifBlank { vehicle?.customerPhone.orEmpty() },
            plate = doc.plate.ifBlank { vehicle?.plate.orEmpty() },
            vehicleTitle = doc.vehicleTitle.ifBlank { vehicle?.title.orEmpty() },
            mileageKm = if (doc.mileageKm > 0L) doc.mileageKm else (vehicle?.mileageKm ?: 0L),
        )
        store.save(issued)
        return issued
    }

    /** يغيّر الحالة إلى حالة مسموحة (قبول أو رفض أو دفع). */
    fun changeStatus(doc: WorkDocument, status: WorkDocStatus, now: Long): WorkDocument? {
        val allowed = when (status) {
            WorkDocStatus.ACCEPTED -> DocumentRules.canAccept(doc)
            WorkDocStatus.REJECTED -> DocumentRules.canReject(doc)
            WorkDocStatus.PAID -> DocumentRules.canMarkPaid(doc)
            else -> false
        }
        if (!allowed) return null
        val updated = doc.copy(
            status = status,
            paidAt = if (status == WorkDocStatus.PAID) now else doc.paidAt,
        )
        store.save(updated)
        return updated
    }

    /** يلغي مستنداً بسبب (سبب الإلغاء مطلوب). */
    fun void(doc: WorkDocument, reason: String, now: Long): WorkDocument? {
        if (!DocumentRules.canVoid(doc)) return null
        val clean = Fields.line(reason, WorkDocLimits.NOTES_MAX)
        if (clean.isBlank()) return null
        val updated = doc.copy(
            status = WorkDocStatus.VOID,
            voidedAt = now,
            voidReason = clean,
        )
        store.save(updated)
        return updated
    }

    /** يحذف مسودة (لا حذف لمستند صادر). */
    fun delete(doc: WorkDocument): Boolean {
        if (!DocumentRules.canDelete(doc)) return false
        store.delete(doc.id)
        return true
    }

    /**
     * يحوّل عرض سعر مقبولاً إلى فاتورة مسودة جديدة تنسخ بنوده.
     *
     * العرض الأصلي لا يتغيّر سوى ما تسمح به حالته.
     */
    fun convertToInvoice(doc: WorkDocument, now: Long): WorkDocument? {
        if (!DocumentRules.canConvertToInvoice(doc)) return null
        val invoice = doc.copy(
            id = Ids.newId("qt", now),
            type = WorkDocType.INVOICE,
            status = WorkDocStatus.DRAFT,
            number = null,
            issuedAt = null,
            sourceQuoteId = doc.id,
            paidAt = null,
            voidedAt = null,
            voidReason = "",
        )
        store.save(invoice)
        return invoice
    }
}
