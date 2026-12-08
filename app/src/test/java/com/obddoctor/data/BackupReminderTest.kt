package com.obddoctor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** اختبارات تذكير النسخة الاحتياطية (منطق خالص). */
class BackupReminderTest {

    private val today = 20_000L

    @Test fun a_disabled_reminder_never_nags() {
        val s = BackupReminder.status(today, 19_000L, 19_000L, 7, true, enabled = false)
        assertEquals(BackupReminderState.DISABLED, s.state)
    }

    @Test fun no_data_means_no_reminder() {
        val s = BackupReminder.status(today, null, 1L, 7, hasData = false)
        assertEquals(BackupReminderState.NO_DATA, s.state)
    }

    @Test fun the_reminder_is_not_due_before_the_interval() {
        val s = BackupReminder.status(today, today - 3L, 1L, 7, true)
        assertEquals(BackupReminderState.NOT_DUE, s.state)
        assertEquals(3L, s.daysSince)
    }

    @Test fun the_reminder_is_due_after_the_interval() {
        val s = BackupReminder.status(today, today - 9L, 1L, 7, true)
        assertEquals(BackupReminderState.OVERDUE, s.state)
        assertEquals(9L, s.daysSince)
    }

    @Test fun the_later_of_last_backup_and_enabled_at_is_used() {
        // آخر نسخة أحدث من التفعيل: العدّاد من آخر نسخة
        val s = BackupReminder.status(today, today - 1L, today - 30L, 7, true)
        assertEquals(BackupReminderState.NOT_DUE, s.state)
        // التفعيل أحدث: العدّاد من التفعيل
        val s2 = BackupReminder.status(today, today - 30L, today - 9L, 7, true)
        assertEquals(BackupReminderState.OVERDUE, s2.state)
    }

    @Test fun without_a_backup_the_count_starts_from_the_enabling_day() {
        val s = BackupReminder.status(today, null, today - 8L, 7, true)
        assertEquals(BackupReminderState.OVERDUE, s.state)
        assertEquals(8L, s.daysSince)
    }

    @Test fun the_last_backup_time_only_moves_on_success() {
        assertEquals(1000L, BackupReminder.nextLastBackupAt(true, 1000L))
        assertNull(BackupReminder.nextLastBackupAt(false, 1000L))
    }
}
