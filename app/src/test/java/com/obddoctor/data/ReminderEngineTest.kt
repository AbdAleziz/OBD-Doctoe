package com.obddoctor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** اختبارات حساب حالة التذكيرات (JVM صرفة، بلا ساعة نظام). */
class ReminderEngineTest {

    private val zone = ZoneId.of("Asia/Baghdad")

    /** 2026-01-01 */
    private val base = LocalDate.of(2026, 1, 1).toEpochDay()

    private fun maintenance(
        intervalKm: Int? = null,
        intervalMonths: Int? = null,
        baseKm: Long? = null,
        baseDay: Long = base,
        snooze: Long? = null,
    ) = Reminder(
        id = "rem_1",
        vin = "VIN",
        kind = ReminderKind.MAINTENANCE,
        note = "",
        dueEpochDay = null,
        category = MaintenanceCategory.OIL,
        customLabel = "",
        baseKm = baseKm,
        baseEpochDay = baseDay,
        intervalKm = intervalKm,
        intervalMonths = intervalMonths,
        status = ReminderStatus.OPEN,
        snoozedUntilEpochDay = snooze,
        createdAt = 0L,
        doneAt = null,
    )

    private fun followUp(due: Long, snooze: Long? = null) = Reminder(
        id = "rem_2",
        vin = "VIN",
        kind = ReminderKind.FOLLOW_UP,
        note = "متابعة",
        dueEpochDay = due,
        category = MaintenanceCategory.OTHER,
        customLabel = "",
        baseKm = null,
        baseEpochDay = base,
        intervalKm = null,
        intervalMonths = null,
        status = ReminderStatus.OPEN,
        snoozedUntilEpochDay = snooze,
        createdAt = 0L,
        doneAt = null,
    )

    private fun reading(km: Long, atMillis: Long) = OdometerReading("odo_1", "VIN", km, atMillis)

    private fun dayMillis(epochDay: Long): Long =
        LocalDate.ofEpochDay(epochDay).atStartOfDay(zone).toInstant().toEpochMilli()

    // ------------------------------------------------------------ تأخير

    @Test fun a_date_past_the_due_day_is_overdue() {
        val r = maintenance(intervalMonths = 1)
        val today = base + 40
        val e = ReminderEngine.evaluate(r, null, today, zone)
        assertEquals(ReminderUrgency.OVERDUE, e.urgency)
        assertEquals(ReminderReason.PAST_DATE, e.reason)
    }

    @Test fun a_distance_past_the_due_km_is_overdue() {
        val r = maintenance(intervalKm = 5000, baseKm = 100000L)
        val e = ReminderEngine.evaluate(r, reading(105000L, dayMillis(base)), base + 1, zone)
        assertEquals(ReminderUrgency.OVERDUE, e.urgency)
        assertEquals(ReminderReason.PAST_KM, e.reason)
        assertEquals(105000L, e.dueKm)
    }

    @Test fun date_and_distance_together_are_overdue() {
        val r = maintenance(intervalKm = 5000, intervalMonths = 1, baseKm = 100000L)
        val e = ReminderEngine.evaluate(r, reading(120000L, dayMillis(base)), base + 40, zone)
        assertEquals(ReminderUrgency.OVERDUE, e.urgency)
    }

    @Test fun a_due_date_coming_soon_is_soon() {
        val r = maintenance(intervalMonths = 1)
        val e = ReminderEngine.evaluate(r, null, base + 20, zone)
        assertEquals(ReminderUrgency.SOON, e.urgency)
        assertEquals(ReminderReason.SOON, e.reason)
    }

    @Test fun a_remaining_distance_under_the_limit_is_soon() {
        val r = maintenance(intervalKm = 5000, baseKm = 100000L)
        val e = ReminderEngine.evaluate(r, reading(104600L, dayMillis(base)), base + 1, zone)
        assertEquals(ReminderUrgency.SOON, e.urgency)
    }

    @Test fun a_fresh_reminder_is_ok() {
        val r = maintenance(intervalKm = 5000, intervalMonths = 6, baseKm = 100000L)
        val e = ReminderEngine.evaluate(r, reading(101000L, dayMillis(base)), base + 1, zone)
        assertEquals(ReminderUrgency.OK, e.urgency)
        assertEquals(ReminderReason.NONE, e.reason)
        assertFalse(e.noNewReading)
    }

    @Test fun a_km_reminder_without_a_new_reading_is_not_counted_as_ok_by_km() {
        val r = maintenance(intervalKm = 5000, baseKm = 100000L)
        val e = ReminderEngine.evaluate(r, null, base + 1, zone)
        assertTrue(e.noNewReading)
        assertEquals(ReminderReason.NO_NEW_READING, e.reason)
    }

    @Test fun a_km_reminder_without_a_new_reading_falls_back_to_the_date() {
        val r = maintenance(intervalKm = 5000, intervalMonths = 1, baseKm = 100000L)
        val e = ReminderEngine.evaluate(r, null, base + 40, zone)
        assertTrue(e.noNewReading)
        assertEquals(ReminderUrgency.OVERDUE, e.urgency)
    }

    @Test fun an_old_reading_is_marked_stale() {
        val r = maintenance(intervalKm = 5000, baseKm = 100000L)
        val old = reading(100100L, dayMillis(base - 100))
        val e = ReminderEngine.evaluate(r, old, base + 1, zone)
        assertTrue(e.readingStale)
    }

    @Test fun a_month_added_to_the_end_of_january_uses_the_calendar() {
        val jan31 = LocalDate.of(2026, 1, 31).toEpochDay()
        val r = maintenance(intervalMonths = 1, baseDay = jan31)
        val due = ReminderEngine.dueDate(r)
        assertEquals(LocalDate.of(2026, 2, 28).toEpochDay(), due)
    }

    @Test fun a_snooze_does_not_change_the_due_date_but_hides_it_until_it_passes() {
        val due = base + 10
        val r = followUp(due, snooze = base + 20)
        val before = ReminderEngine.evaluate(r, null, base + 12, zone)
        assertEquals(ReminderUrgency.OK, before.urgency)
        assertTrue(before.snoozed)
        assertEquals(due, before.dueEpochDay)
        val after = ReminderEngine.evaluate(r, null, base + 20, zone)
        assertEquals(ReminderUrgency.DUE, after.urgency)
    }

    @Test fun a_follow_up_is_due_on_its_day() {
        val r = followUp(base + 5)
        val e = ReminderEngine.evaluate(r, null, base + 5, zone)
        assertEquals(ReminderUrgency.DUE, e.urgency)
        assertEquals(ReminderReason.DUE_TODAY, e.reason)
    }

    @Test fun a_follow_up_past_its_day_is_overdue() {
        val r = followUp(base + 5)
        val e = ReminderEngine.evaluate(r, null, base + 6, zone)
        assertEquals(ReminderUrgency.OVERDUE, e.urgency)
    }

    // -------------------------------------------------------- تجديد الدورة

    @Test fun renew_closes_the_old_reminder_and_opens_a_new_cycle() {
        val r = maintenance(intervalKm = 5000, baseKm = 100000L)
        val (closed, next) = ReminderEngine.renew(r, 120000L, base + 10, 999L, "rem_new")
        assertEquals(ReminderStatus.DONE, closed.status)
        assertEquals(999L, closed.doneAt)
        assertEquals(ReminderStatus.OPEN, next.status)
        assertEquals(120000L, next.baseKm)
        assertEquals(base + 10, next.baseEpochDay)
        assertEquals(5000, next.intervalKm)
        assertEquals("rem_new", next.id)
    }

    // ------------------------------------------------------- إشعار واحد

    @Test fun one_notification_per_day_only() {
        assertTrue(ReminderEngine.shouldNotify(100L, null, 3))
        assertFalse(ReminderEngine.shouldNotify(100L, 100L, 3))
        assertTrue(ReminderEngine.shouldNotify(101L, 100L, 3))
        assertFalse(ReminderEngine.shouldNotify(100L, null, 0))
    }

    // -------------------------------------------------- سياسة قراءة العدّاد

    @Test fun a_lower_reading_needs_an_explicit_approval() {
        val last = OdometerReading("odo_1", "VIN", 100000L, 1000L)
        assertTrue(OdometerPolicy.needsApproval(last, 99000L))
        assertFalse(OdometerPolicy.autoAdd(last, 99000L))
        assertFalse(OdometerPolicy.needsApproval(last, 100000L))
        assertTrue(OdometerPolicy.autoAdd(last, 100001L))
        assertTrue(OdometerPolicy.autoAdd(null, 1L))
        assertFalse(OdometerPolicy.autoAdd(last, 0L))
    }

    // ---------------------------------------------------------- المتابعة

    @Test fun a_follow_up_without_a_date_has_no_due_date() {
        val r = followUp(base + 3)
        assertEquals(base + 3, ReminderEngine.dueDate(r))
        assertNull(ReminderEngine.dueKm(r))
    }
}
