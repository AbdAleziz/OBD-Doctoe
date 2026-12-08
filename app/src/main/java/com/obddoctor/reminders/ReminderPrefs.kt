package com.obddoctor.reminders

import android.content.Context
import android.content.SharedPreferences

/**
 * إعدادات التذكيرات وآخر إشعار وآخر نسخة احتياطية.
 *
 * **لا تدخل النسخة الاحتياطية**: إعدادات جهاز لا بيانات ورشة، فنسخة
 * مستعادة على هاتف جديد لا تعني أن الهاتف الجديد نُسخ.
 */
class ReminderPrefs(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** هل فعّل المستخدم التذكير بالإشعار؟ */
    var notificationsEnabled: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATIONS, false)
        set(value) = prefs.edit().putBoolean(KEY_NOTIFICATIONS, value).apply()

    /** يوم آخر إشعار (epochDay): لإشعار واحد مجمّع في اليوم. */
    var lastNotifiedDay: Long?
        get() = if (prefs.contains(KEY_LAST_NOTIFIED)) prefs.getLong(KEY_LAST_NOTIFIED, 0L) else null
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_LAST_NOTIFIED) else putLong(KEY_LAST_NOTIFIED, value) }.apply()
        }

    /** هل فعّل المستخدم تذكير النسخة الاحتياطية؟ */
    var backupReminderEnabled: Boolean
        get() = prefs.getBoolean(KEY_BACKUP_ENABLED, false)
        set(value) = prefs.edit().putBoolean(KEY_BACKUP_ENABLED, value).apply()

    /** يوم تفعيل تذكير النسخة الاحتياطية (epochDay). */
    var backupEnabledAt: Long
        get() = prefs.getLong(KEY_BACKUP_ENABLED_AT, 0L)
        set(value) = prefs.edit().putLong(KEY_BACKUP_ENABLED_AT, value).apply()

    /** وقت آخر نسخة احتياطية **ناجحة** (epoch millis) أو null. */
    var lastBackupAt: Long?
        get() = if (prefs.contains(KEY_LAST_BACKUP)) prefs.getLong(KEY_LAST_BACKUP, 0L) else null
        set(value) {
            prefs.edit().apply { if (value == null) remove(KEY_LAST_BACKUP) else putLong(KEY_LAST_BACKUP, value) }.apply()
        }

    /** فترة تذكير النسخة الاحتياطية بالأيام. */
    var backupIntervalDays: Int
        get() = prefs.getInt(KEY_BACKUP_INTERVAL, 7)
        set(value) = prefs.edit().putInt(KEY_BACKUP_INTERVAL, value).apply()

    companion object {
        /** اسم ملف التفضيلات. */
        const val NAME = "workshop_reminders"

        private const val KEY_NOTIFICATIONS = "notifications_enabled"
        private const val KEY_LAST_NOTIFIED = "last_notified_day"
        private const val KEY_BACKUP_ENABLED = "backup_reminder_enabled"
        private const val KEY_BACKUP_ENABLED_AT = "backup_enabled_at"
        private const val KEY_LAST_BACKUP = "last_backup_at"
        private const val KEY_BACKUP_INTERVAL = "backup_interval_days"
    }
}
