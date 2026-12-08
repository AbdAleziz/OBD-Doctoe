package com.obddoctor.data

/** حالة تذكير النسخة الاحتياطية. */
enum class BackupReminderState {
    /** التذكير غير مفعّل. */
    DISABLED,

    /** لا توجد بيانات في التطبيق: لا تذكير. */
    NO_DATA,

    /** لم يحن وقت التذكير بعد. */
    NOT_DUE,

    /** حان وقت التذكير (متأخر). */
    OVERDUE,
}

/** نتيجة حساب تذكير النسخة الاحتياطية. */
data class BackupReminderStatus(
    val state: BackupReminderState,
    /** أيام منذ آخر نسخة (أو منذ التفعيل). */
    val daysSince: Long?,
)

/**
 * تذكير النسخة الاحتياطية: منطق خالص بلا أندرويد.
 *
 * التذكير **تذكير فقط**: لا كتابة تلقائية ولا مشاركة تلقائية ولا حفظ
 * كلمة مرور. المتأخر = اليوم − max(آخر نسخة، يوم التفعيل) ≥ الفترة.
 */
object BackupReminder {

    /** الفترة الافتراضية بالأيام. */
    const val DEFAULT_INTERVAL_DAYS = 7

    /** الفترات المعروضة للمستخدم (بالأيام). */
    val INTERVAL_OPTIONS = listOf(3, 7, 14, 30)

    /**
     * حالة التذكير.
     *
     * @param today اليوم الحالي (epochDay).
     * @param lastBackupAt يوم آخر نسخة **ناجحة** (epochDay) أو null.
     * @param enabledAt يوم تفعيل التذكير (epochDay).
     * @param intervalDays الفترة بالأيام.
     * @param hasData هل في التطبيق بيانات أصلاً.
     * @param enabled هل التذكير مفعّل.
     */
    fun status(
        today: Long,
        lastBackupAt: Long?,
        enabledAt: Long,
        intervalDays: Int,
        hasData: Boolean,
        enabled: Boolean = true,
    ): BackupReminderStatus {
        if (!enabled) return BackupReminderStatus(BackupReminderState.DISABLED, null)
        if (!hasData) return BackupReminderStatus(BackupReminderState.NO_DATA, null)
        val base = maxOf(lastBackupAt ?: Long.MIN_VALUE, enabledAt)
        val days = today - base
        val state = if (days >= intervalDays) {
            BackupReminderState.OVERDUE
        } else {
            BackupReminderState.NOT_DUE
        }
        return BackupReminderStatus(state, days)
    }

    /**
     * وقت آخر نسخة بعد محاولة كتابة.
     *
     * لا يتغيّر إلا عند **نجاح** الكتابة الفعلية: لا عند فتح الشاشة ولا
     * عند إلغاء المنتقي ولا عند فشل الكتابة.
     */
    fun nextLastBackupAt(writeSucceeded: Boolean, now: Long): Long? =
        if (writeSucceeded) now else null
}
