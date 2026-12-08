package com.obddoctor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * اختبارات إحصائيات الورشة: استنتاج الشغلات، والعدّ الشهري، وعدّ الأكواد.
 *
 * كل التواريخ ثابتة بالمنطقة الزمنية Asia/Baghdad حتى تكون النتائج واحدة على كل جهاز.
 */
class WorkshopStatsTest {

    private val zone = ZoneId.of("Asia/Baghdad")
    private val vin = "4T1BF1FK5JU000000"
    private val vin2 = "5NPE24AF8FH000001"
    private val manual = "MANUAL-xxxx"

    private fun ts(y: Int, m: Int, d: Int, h: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    private fun ev(vin: String, status: JobStatus, at: Long, id: String) = JobEvent(id, vin, status, at)

    private fun snap(id: String, at: Long, vararg codes: FaultCode) = FaultSnapshot(
        id = id,
        vin = vin,
        carTitle = "Toyota Camry",
        timestamp = at,
        kind = SnapshotKind.SCAN,
        mil = false,
        codes = codes.toList(),
    )

    // ------------------------------------------------------- استنتاج الشغلات

    @Test fun a_normal_job_opens_at_received_and_closes_at_repaired() {
        val jobs = deriveJobs(listOf(
            ev(vin, JobStatus.RECEIVED, ts(2026, 1, 10, 9), "e1"),
            ev(vin, JobStatus.INSPECTING, ts(2026, 1, 10, 11), "e2"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 1, 12, 15), "e3"),
        ))
        assertEquals(1, jobs.size)
        val j = jobs[0]
        assertEquals(vin, j.vin)
        assertEquals(ts(2026, 1, 10, 9), j.openedAt)
        assertEquals(ts(2026, 1, 12, 15), j.closedAt)
        assertEquals(ts(2026, 1, 10, 9), j.receivedAt)
        assertEquals(54L * 3600_000L, j.repairMs ?: -1L)
    }

    @Test fun a_job_that_skips_received_still_is_a_job() {
        val jobs = deriveJobs(listOf(
            ev(vin, JobStatus.INSPECTING, ts(2026, 1, 10, 9), "e1"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 1, 11, 9), "e2"),
        ))
        assertEquals(1, jobs.size)
        assertEquals(ts(2026, 1, 10, 9), jobs[0].openedAt)
        assertEquals(ts(2026, 1, 11, 9), jobs[0].closedAt)
        assertNull(jobs[0].receivedAt)
        assertNull(jobs[0].repairMs)
    }

    @Test fun a_new_job_opens_after_a_repaired_event() {
        val jobs = deriveJobs(listOf(
            ev(vin, JobStatus.RECEIVED, ts(2026, 1, 10, 9), "e1"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 1, 11, 9), "e2"),
            ev(vin, JobStatus.INSPECTING, ts(2026, 1, 12, 9), "e3"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 1, 13, 9), "e4"),
        ))
        assertEquals(2, jobs.size)
        assertEquals(ts(2026, 1, 10, 9), jobs[0].openedAt)
        assertEquals(ts(2026, 1, 11, 9), jobs[0].closedAt)
        assertEquals(ts(2026, 1, 12, 9), jobs[1].openedAt)
        assertEquals(ts(2026, 1, 13, 9), jobs[1].closedAt)
        assertNull(jobs[1].receivedAt)
    }

    @Test fun two_events_with_the_same_stage_count_as_one() {
        val jobs = deriveJobs(listOf(
            ev(vin, JobStatus.RECEIVED, ts(2026, 1, 10, 9), "e1"),
            ev(vin, JobStatus.RECEIVED, ts(2026, 1, 10, 10), "e2"),
            ev(vin, JobStatus.INSPECTING, ts(2026, 1, 10, 11), "e3"),
            ev(vin, JobStatus.INSPECTING, ts(2026, 1, 10, 12), "e4"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 1, 11, 9), "e5"),
        ))
        assertEquals(1, jobs.size)
        assertEquals(ts(2026, 1, 10, 9), jobs[0].openedAt)
        assertEquals(ts(2026, 1, 11, 9), jobs[0].closedAt)
    }

    @Test fun several_cars_are_counted_separately() {
        val jobs = deriveJobs(listOf(
            ev(vin, JobStatus.RECEIVED, ts(2026, 1, 10, 9), "e1"),
            ev(vin2, JobStatus.RECEIVED, ts(2026, 1, 10, 10), "e2"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 1, 11, 9), "e3"),
            ev(vin2, JobStatus.REPAIRED, ts(2026, 1, 12, 9), "e4"),
        ))
        assertEquals(2, jobs.size)
        assertEquals(vin, jobs[0].vin)
        assertEquals(vin2, jobs[1].vin)
        assertEquals(ts(2026, 1, 10, 9), jobs[0].receivedAt)
        assertEquals(ts(2026, 1, 10, 10), jobs[1].receivedAt)
    }

    @Test fun a_manual_car_is_counted_like_any_other_car() {
        val jobs = deriveJobs(listOf(
            ev(manual, JobStatus.RECEIVED, ts(2026, 1, 10, 9), "e1"),
            ev(manual, JobStatus.REPAIRED, ts(2026, 1, 11, 9), "e2"),
        ))
        assertEquals(1, jobs.size)
        assertEquals(manual, jobs[0].vin)
        assertEquals(ts(2026, 1, 10, 9), jobs[0].receivedAt)
        assertEquals(24L * 3600_000L, jobs[0].repairMs ?: -1L)
    }

    // --------------------------------------------------------- العدّ الشهري

    @Test fun a_job_is_counted_in_the_month_of_each_of_its_events() {
        val events = listOf(
            ev(vin, JobStatus.RECEIVED, ts(2026, 1, 31, 23), "e1"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 2, 1, 1), "e2"),
        )
        val jobs = deriveJobs(events)
        val rows = monthlyStats(jobs, StatsRange.ALL, ts(2026, 2, 15), zone, events.minOf { it.at })
        assertEquals(2, rows.size)
        assertEquals("2026-01", rows[0].month)
        assertEquals(1, rows[0].received ?: -1)
        assertEquals(0, rows[0].completed ?: -1)
        assertEquals("2026-02", rows[1].month)
        assertEquals(0, rows[1].received ?: -1)
        assertEquals(1, rows[1].completed ?: -1)
        // مدة الإصلاح تُنسب إلى شهر الإنجاز
        assertEquals(2L * 3600_000L, rows[1].avgRepairMs ?: -1L)
        assertNull(rows[0].avgRepairMs)
    }

    @Test fun a_job_that_crosses_the_year_is_split_between_two_months() {
        val events = listOf(
            ev(vin, JobStatus.RECEIVED, ts(2025, 12, 30, 9), "e1"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 1, 2, 9), "e2"),
        )
        val jobs = deriveJobs(events)
        val rows = monthlyStats(jobs, StatsRange.ALL, ts(2026, 1, 15), zone, events.minOf { it.at })
        assertEquals(2, rows.size)
        assertEquals("2025-12", rows[0].month)
        assertEquals(1, rows[0].received ?: -1)
        assertEquals("2026-01", rows[1].month)
        assertEquals(1, rows[1].completed ?: -1)
    }

    @Test fun the_average_and_the_median_use_only_received_and_repaired_jobs() {
        val events = listOf(
            ev(vin, JobStatus.RECEIVED, ts(2026, 3, 1, 0), "e1"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 3, 1, 10), "e2"),
            ev(vin2, JobStatus.RECEIVED, ts(2026, 3, 2, 0), "e3"),
            ev(vin2, JobStatus.REPAIRED, ts(2026, 3, 2, 20), "e4"),
            ev(manual, JobStatus.RECEIVED, ts(2026, 3, 3, 0), "e5"),
            ev(manual, JobStatus.REPAIRED, ts(2026, 3, 4, 6), "e6"),
            ev(vin, JobStatus.RECEIVED, ts(2026, 3, 4, 0), "e7"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 3, 5, 16), "e8"),
            ev(vin2, JobStatus.INSPECTING, ts(2026, 3, 6, 0), "e9"),
            ev(vin2, JobStatus.REPAIRED, ts(2026, 3, 6, 5), "e10"),
        )
        val jobs = deriveJobs(events)
        assertEquals(5, jobs.size)
        val rows = monthlyStats(jobs, StatsRange.ALL, ts(2026, 3, 15), zone, events.minOf { it.at })
        assertEquals(1, rows.size)
        val row = rows[0]
        assertEquals("2026-03", row.month)
        assertEquals(4, row.received ?: -1)
        assertEquals(5, row.completed ?: -1)
        assertEquals(4, row.n ?: -1)
        assertEquals(1, row.excluded ?: -1)
        // المتوسط 25 ساعة (10+20+30+40 على 4)، والوسيط العنصر الأوسط الأصغر: 20 ساعة
        assertEquals(25L * 3600_000L, row.avgRepairMs ?: -1L)
        assertEquals(20L * 3600_000L, row.medianRepairMs ?: -1L)
    }

    @Test fun a_job_without_received_is_excluded_and_counted() {
        val events = listOf(
            ev(vin, JobStatus.INSPECTING, ts(2026, 3, 1, 0), "e1"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 3, 1, 5), "e2"),
        )
        val jobs = deriveJobs(events)
        val rows = monthlyStats(jobs, StatsRange.ALL, ts(2026, 3, 15), zone, events.minOf { it.at })
        assertEquals(1, rows.size)
        assertEquals(0, rows[0].n ?: -1)
        assertEquals(1, rows[0].excluded ?: -1)
        assertNull(rows[0].avgRepairMs)
        assertNull(rows[0].medianRepairMs)
    }

    @Test fun months_before_the_first_event_have_no_data_and_not_zeros() {
        val events = listOf(ev(vin, JobStatus.RECEIVED, ts(2026, 3, 10, 9), "e1"))
        val jobs = deriveJobs(events)
        val rows = monthlyStats(jobs, StatsRange.LAST_12_MONTHS, ts(2026, 3, 15), zone, events.minOf { it.at })
        assertEquals(12, rows.size)
        assertEquals("2025-04", rows[0].month)
        assertFalse(rows[0].hasData)
        assertNull(rows[0].received)
        assertNull(rows[0].completed)
        assertNull(rows[0].n)
        assertEquals("2026-03", rows[11].month)
        assertTrue(rows[11].hasData)
    }

    @Test fun the_last_three_months_range_covers_exactly_three_months() {
        val events = listOf(
            ev(vin, JobStatus.RECEIVED, ts(2026, 2, 10, 9), "e1"),
            ev(vin, JobStatus.REPAIRED, ts(2026, 2, 12, 9), "e2"),
        )
        val jobs = deriveJobs(events)
        val rows = monthlyStats(jobs, StatsRange.LAST_3_MONTHS, ts(2026, 3, 15), zone, events.minOf { it.at })
        assertEquals(3, rows.size)
        assertEquals("2026-01", rows[0].month)
        assertFalse(rows[0].hasData)
        assertTrue(rows[1].hasData)
        assertEquals(1, rows[1].received ?: -1)
        assertEquals("2026-03", rows[2].month)
    }

    @Test fun an_empty_event_list_gives_an_empty_table() {
        assertTrue(deriveJobs(emptyList()).isEmpty())
        assertTrue(monthlyStats(emptyList(), StatsRange.ALL, ts(2026, 3, 15), zone).isEmpty())
        assertTrue(monthlyStats(emptyList(), StatsRange.LAST_3_MONTHS, ts(2026, 3, 15), zone).isEmpty())
    }

    @Test fun the_month_key_follows_the_zone_it_is_given() {
        val at = ts(2026, 3, 1, 0)
        assertEquals("2026-03", monthKey(at, zone))
        assertEquals("2026-02", monthKey(at, ZoneId.of("UTC")))
        assertEquals("2026-03-01", dayKey(at, zone))
    }

    // ----------------------------------------------------------- عدّ الأكواد

    @Test fun the_same_code_twice_in_one_day_counts_once() {
        val stats = codeStats(listOf(
            snap("s1", ts(2026, 1, 10, 9), FaultCode("P0300")),
            snap("s2", ts(2026, 1, 10, 14), FaultCode("P0300")),
            snap("s3", ts(2026, 1, 11, 9), FaultCode("P0300")),
        ), zone)
        assertEquals(1, stats.top.size)
        assertEquals(2, stats.top[0].count)
    }

    @Test fun a_pending_code_is_not_counted() {
        val stats = codeStats(listOf(
            snap("s1", ts(2026, 1, 10, 9), FaultCode("P0171", pending = true)),
            snap("s2", ts(2026, 1, 11, 9), FaultCode("P0300")),
        ), zone)
        assertEquals(1, stats.top.size)
        assertEquals("P0300", stats.top[0].code)
        assertEquals(1, stats.pendingExcluded)
    }

    @Test fun codes_with_the_same_count_are_ordered_by_code() {
        val stats = codeStats(listOf(
            snap("s1", ts(2026, 1, 10, 9), FaultCode("P0300"), FaultCode("P0101")),
            snap("s2", ts(2026, 1, 10, 9), FaultCode("P0300"), FaultCode("P0101")),
        ), zone)
        assertEquals(2, stats.top.size)
        assertEquals("P0101", stats.top[0].code)
        assertEquals("P0300", stats.top[1].code)
    }

    @Test fun only_the_top_ten_codes_are_returned() {
        val all = (1..12).map { "P01" + it.toString().padStart(2, '0') }
        val snapshots = all.mapIndexed { index, code ->
            FaultSnapshot(
                id = "s" + index,
                vin = vin,
                carTitle = "Toyota Camry",
                timestamp = ts(2026, 1, 10, 9),
                kind = SnapshotKind.SCAN,
                mil = false,
                codes = listOf(FaultCode(code)),
            )
        }
        val stats = codeStats(snapshots, zone)
        assertEquals(10, stats.top.size)
        assertEquals("P0101", stats.top[0].code)
        assertEquals("P0110", stats.top[9].code)
    }
}
