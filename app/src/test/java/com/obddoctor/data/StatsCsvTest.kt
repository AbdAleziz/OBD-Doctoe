package com.obddoctor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * اختبارات تصدير إحصائيات الورشة إلى CSV: الاقتباس، وحماية المعادلات،
 * والقيمة الغائبة، وخلوّ الملف من البيانات الشخصية.
 */
class StatsCsvTest {

    private val zone = ZoneId.of("Asia/Baghdad")
    private val vin = "4T1BF1FK5JU000000"

    private fun ts(y: Int, m: Int, d: Int, h: Int = 0): Long =
        LocalDateTime.of(y, m, d, h, 0).atZone(zone).toInstant().toEpochMilli()

    @Test fun the_headers_are_the_agreed_ones() {
        assertEquals(
            "month,received,completed,avg_repair_hours,median_repair_hours,repair_n,excluded_n",
            StatsCsv.MONTHS_HEADER,
        )
        assertEquals("code,count,title", StatsCsv.CODES_HEADER)
    }

    @Test fun a_field_with_a_comma_is_quoted() {
        assertEquals("\"a,b\"", StatsCsv.escapeText("a,b"))
    }

    @Test fun a_field_with_a_quote_is_quoted_and_the_quote_is_doubled() {
        assertEquals("\"a\"\"b\"", StatsCsv.escapeText("a\"b"))
    }

    @Test fun a_field_with_a_new_line_is_quoted() {
        assertEquals("\"a\nb\"", StatsCsv.escapeText("a\nb"))
        assertEquals("\"a\r\nb\"", StatsCsv.escapeText("a\r\nb"))
    }

    @Test fun a_text_field_that_looks_like_a_formula_is_protected() {
        assertEquals("'=1+1", StatsCsv.escapeText("=1+1"))
        assertEquals("'+1", StatsCsv.escapeText("+1"))
        assertEquals("'-x", StatsCsv.escapeText("-x"))
        assertEquals("'@a", StatsCsv.escapeText("@a"))
        assertEquals("normal", StatsCsv.escapeText("normal"))
    }

    @Test fun numbers_are_written_as_plain_numbers() {
        val csv = StatsCsv.monthsCsv(
            listOf(MonthStats("2026-01", 3, 2, 3_600_000L, 7_200_000L, 2, 1)),
        )
        val lines = csv.trim().lines()
        assertEquals("2026-01,3,2,1.00,2.00,2,1", lines[1])
    }

    @Test fun an_absent_value_is_an_empty_cell_and_not_a_zero() {
        val csv = StatsCsv.monthsCsv(
            listOf(MonthStats("2026-01", null, null, null, null, null, null)),
        )
        val cells = csv.trim().lines()[1].split(",")
        assertEquals(7, cells.size)
        assertEquals("2026-01", cells[0])
        assertTrue(cells.drop(1).all { it.isEmpty() })
    }

    @Test fun a_month_without_repairs_keeps_zeros_and_empty_durations() {
        val csv = StatsCsv.monthsCsv(listOf(MonthStats("2026-01", 0, 0, null, null, 0, 0)))
        val cells = csv.trim().lines()[1].split(",")
        assertEquals(listOf("2026-01", "0", "0", "", "", "0", "0"), cells)
    }

    @Test fun the_codes_file_quotes_a_title_with_a_comma() {
        val csv = StatsCsv.codesCsv(listOf(CodeStat("P0300", 5, "Misfire, random")))
        val lines = csv.trim().lines()
        assertEquals("code,count,title", lines[0])
        assertEquals("P0300,5,\"Misfire, random\"", lines[1])
    }

    @Test fun a_code_that_looks_like_a_formula_is_protected_in_the_file() {
        val csv = StatsCsv.codesCsv(listOf(CodeStat("=cmd", 1, "+cmd")))
        val cells = csv.trim().lines()[1].split(",")
        assertEquals("'=cmd", cells[0])
        assertEquals("1", cells[1])
        assertEquals("'+cmd", cells[2])
    }

    @Test fun the_hours_use_a_dot_and_two_decimals() {
        assertEquals("0.00", StatsCsv.hoursText(0L))
        assertEquals("1.50", StatsCsv.hoursText(5_400_000L))
        assertEquals("25.00", StatsCsv.hoursText(90_000_000L))
        assertEquals("24.00", StatsCsv.hoursText(86_400_000L))
    }

    @Test fun the_file_names_follow_the_agreed_pattern() {
        assertEquals("workshop_months_2026-01.csv", StatsCsv.monthsFileName("2026-01"))
        assertEquals("workshop_codes_2026-01.csv", StatsCsv.codesFileName("2026-01"))
    }

    @Test fun a_file_name_is_sanitised() {
        assertEquals("a_b_c", StatsCsv.sanitizeName("a b/c"))
        assertEquals("2026-01", StatsCsv.sanitizeName("2026-01"))
        assertEquals("workshop_months_2026_01.csv", StatsCsv.monthsFileName("2026/01"))
    }

    @Test fun the_produced_csv_carries_no_personal_data() {
        val events = listOf(
            JobEvent("e1", vin, JobStatus.RECEIVED, ts(2026, 1, 10, 9)),
            JobEvent("e2", vin, JobStatus.REPAIRED, ts(2026, 1, 11, 9)),
        )
        val jobs = deriveJobs(events)
        val months = monthlyStats(jobs, StatsRange.ALL, ts(2026, 1, 12), zone, events.minOf { it.at })
        val codes = codeStats(listOf(
            FaultSnapshot(
                id = "s1",
                vin = vin,
                carTitle = "Toyota Camry",
                timestamp = ts(2026, 1, 10, 9),
                kind = SnapshotKind.SCAN,
                mil = false,
                codes = listOf(FaultCode("P0300")),
            ),
        ), zone)
        val text = StatsCsv.monthsCsv(months) + StatsCsv.codesCsv(codes.top)
        assertFalse("the vin leaked", text.contains(vin))
        assertFalse("the phone leaked", text.contains("07701234567"))
        assertFalse("the plate leaked", text.contains("ABC-123"))
        assertFalse("the customer name leaked", text.contains("أبو علي"))
        assertFalse("the car title leaked", text.contains("Toyota Camry"))
    }

    @Test fun tab_and_carriage_return_prefixes_are_neutralised() {
        assertEquals("'\tcmd", StatsCsv.escapeText("\tcmd"))
        assertEquals("\"'\rcmd\"", StatsCsv.escapeText("\rcmd"))
    }
}
