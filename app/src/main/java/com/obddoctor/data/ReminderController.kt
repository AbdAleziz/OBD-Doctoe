package com.obddoctor.data

/**
 * عمليات التذكيرات: حفظ، حذف، تأجيل، استبعاد، وتجديد الدورة.
 *
 * كل عملية ترجع النتيجة أو null إن رُفضت: لا تُحفظ حالة غير مسموحة.
 *Logic نقي بلا أندرويد فيُختبر على JVM.
 */
class ReminderController(private val store: ReminderStore) {

    /** يحفظ تذكيراً. */
    fun save(reminder: Reminder): Reminder? {
        runCatching { store.saveReminder(reminder) }.getOrNull() ?: return null
        return reminder
    }

    /** يحذف تذكيراً. */
    fun delete(id: String): Boolean = runCatching { store.deleteReminder(id) }.isSuccess

    /** يؤجل تذكيراً (لا يغيّر الاستحقاق الأصلي المعروض). */
    fun snooze(reminder: Reminder, today: Long, days: Long): Reminder? =
        save(reminder.copy(snoozedUntilEpochDay = today + days.coerceAtLeast(1L)))

    /** يستبعد تذكيراً. */
    fun dismiss(reminder: Reminder): Reminder? =
        save(reminder.copy(status = ReminderStatus.DISMISSED))

    /**
     * «تم وجدّد»: يقفل التذكير وينشئ دورة جديدة.
     *
     * التذكير القديم يبقى في السجل (منتهٍ)، والجديد يبدأ من آخر قراءة.
     */
    fun renew(
        reminder: Reminder,
        newBaseKm: Long?,
        today: Long,
        now: Long,
        newId: String,
    ): Reminder? {
        val (closed, next) = ReminderEngine.renew(reminder, newBaseKm, today, now, newId)
        runCatching {
            store.saveReminder(closed)
            store.saveReminder(next)
        }.getOrNull() ?: return null
        return next
    }
}
