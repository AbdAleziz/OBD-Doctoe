package com.obddoctor.report

import com.obddoctor.data.BatteryResult
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.FuelTrimRecord
import com.obddoctor.data.MeasurePhase
import com.obddoctor.data.SnapshotKind
import com.obddoctor.obd.BankTrim
import com.obddoctor.obd.BatteryRating
import com.obddoctor.obd.FuelTrimVerdict
import com.obddoctor.obd.LoopState
import com.obddoctor.obd.TrimSeverity
import com.obddoctor.obd.TrimStep
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * مقارنة القياسات قبل الإصلاح وبعده: اختيار الزوج، ومقارنة الوقود، ومقارنة البطارية.
 *
 * المبدأ: ما لا قيمة بلا تحقق، فبلا قياسين موسومين لنفس السيارة لا مقارنة.
 */
class BeforeAfterTest {

    private val vin = "4T1BF1FK5JU000000"

    private fun snap(timestamp: Long, v: String = vin) = FaultSnapshot(
        id = "s$timestamp",
        vin = v,
        carTitle = "Toyota Camry",
        timestamp = timestamp,
        kind = SnapshotKind.SCAN,
        mil = false,
        codes = emptyList(),
    )

    private fun trim(
        id: String,
        timestamp: Long,
        phase: MeasurePhase,
        verdict: FuelTrimVerdict = FuelTrimVerdict.ATTENTION,
        banks: List<BankTrim> = listOf(
            BankTrim(1, TrimStep.IDLE, 9f, 9f, 18f, 12, TrimSeverity.PROBLEM),
        ),
        v: String = vin,
    ) = FuelTrimRecord(
        id = id,
        vin = v,
        timestamp = timestamp,
        verdict = verdict,
        severity = TrimSeverity.ATTENTION,
        loopState = LoopState.CLOSED,
        blockReason = null,
        causes = emptyList(),
        dtcCount = 0,
        dtcCodes = emptyList(),
        coolantC = 90f,
        banks = banks,
        samples = emptyList(),
        phase = phase,
    )

    private fun battery(
        id: String,
        timestamp: Long,
        phase: MeasurePhase,
        resting: Float? = null,
        cranking: Float? = 9.4f,
        running: Float? = 13.1f,
        runningFast: Float? = null,
        crankingManual: Boolean = false,
        runningManual: Boolean = false,
    ) = BatteryResult(
        id = id,
        vin = vin,
        timestamp = timestamp,
        resting = resting,
        cranking = cranking,
        running = running,
        runningFast = runningFast,
        crankingManual = crankingManual,
        runningManual = runningManual,
        phase = phase,
    )

    // ------------------------------------------------------- اختيار الزوج

    @Test fun records_without_a_stage_are_never_compared() {
        val records = listOf(
            trim("b", 4000L, MeasurePhase.UNSET),
            trim("a", 6000L, MeasurePhase.UNSET),
        )
        assertNull(BeforeAfter.selectTrimPair(records, snap(5000L), snap(9000L)))
    }

    @Test fun the_before_record_is_the_newest_one_not_later_than_the_after_snapshot() {
        val records = listOf(
            trim("old", 1000L, MeasurePhase.BEFORE),
            trim("new", 4000L, MeasurePhase.BEFORE),
            trim("later", 9500L, MeasurePhase.BEFORE),
            trim("a", 6000L, MeasurePhase.AFTER),
        )
        val pair = BeforeAfter.selectTrimPair(records, snap(5000L), snap(9000L))
        assertEquals("new", pair?.first?.id)
    }

    @Test fun the_after_record_must_be_later_than_the_before_one() {
        val records = listOf(
            trim("b", 4000L, MeasurePhase.BEFORE),
            trim("a", 3000L, MeasurePhase.AFTER),
        )
        assertNull(BeforeAfter.selectTrimPair(records, snap(5000L), snap(9000L)))
    }

    @Test fun a_pair_is_found_when_the_after_record_is_later() {
        val records = listOf(
            trim("b", 4000L, MeasurePhase.BEFORE),
            trim("a", 6000L, MeasurePhase.AFTER),
        )
        val pair = BeforeAfter.selectTrimPair(records, snap(5000L), snap(9000L))
        assertEquals("b", pair?.first?.id)
        assertEquals("a", pair?.second?.id)
    }

    @Test fun records_of_another_car_are_ignored() {
        val records = listOf(
            trim("b", 4000L, MeasurePhase.BEFORE, v = "OTHER-VIN-0000000000"),
            trim("a", 6000L, MeasurePhase.AFTER, v = "OTHER-VIN-0000000000"),
        )
        assertNull(BeforeAfter.selectTrimPair(records, snap(5000L), snap(9000L)))
    }

    @Test fun an_empty_or_a_different_vin_gives_no_comparison() {
        val records = listOf(
            trim("b", 4000L, MeasurePhase.BEFORE),
            trim("a", 6000L, MeasurePhase.AFTER),
        )
        assertNull(BeforeAfter.selectTrimPair(records, snap(5000L, ""), snap(9000L)))
        assertNull(BeforeAfter.selectTrimPair(records, snap(5000L, "AAA"), snap(9000L, "BBB")))
    }

    // ------------------------------------------------------ مقارنة الوقود

    @Test fun a_smaller_trim_after_the_repair_is_an_improvement() {
        val before = trim("b", 1000L, MeasurePhase.BEFORE)
        val after = trim(
            "a", 2000L, MeasurePhase.AFTER,
            banks = listOf(BankTrim(1, TrimStep.IDLE, 2f, 1.2f, 3.2f, 12, TrimSeverity.NORMAL)),
        )
        val c = BeforeAfter.compareTrim(before, after)!!
        assertEquals(CompareStatus.IMPROVED, c.status)
        assertEquals(18f, c.beforeTotal, 0.001f)
        assertEquals(3.2f, c.afterTotal, 0.001f)
        assertEquals(1, c.bank)
        assertEquals(TrimStep.IDLE, c.step)
    }

    @Test fun a_worse_trim_is_reported_and_not_hidden() {
        val before = trim(
            "b", 1000L, MeasurePhase.BEFORE,
            banks = listOf(BankTrim(1, TrimStep.IDLE, 2f, 1.2f, 3.2f, 12, TrimSeverity.NORMAL)),
        )
        val after = trim("a", 2000L, MeasurePhase.AFTER)
        val c = BeforeAfter.compareTrim(before, after)!!
        assertEquals(CompareStatus.WORSE, c.status)
    }

    @Test fun a_difference_inside_the_tolerance_is_unchanged() {
        val before = trim(
            "b", 1000L, MeasurePhase.BEFORE,
            banks = listOf(BankTrim(1, TrimStep.IDLE, 5f, 5f, 10f, 12, TrimSeverity.ATTENTION)),
        )
        val after = trim(
            "a", 2000L, MeasurePhase.AFTER,
            banks = listOf(BankTrim(1, TrimStep.IDLE, 4.8f, 4.8f, 9.6f, 12, TrimSeverity.ATTENTION)),
        )
        val c = BeforeAfter.compareTrim(before, after)!!
        assertEquals(CompareStatus.SAME, c.status)
    }

    @Test fun verdicts_that_cannot_be_compared_give_no_result() {
        val noVerdict = listOf(
            FuelTrimVerdict.BLOCKED,
            FuelTrimVerdict.UNCERTAIN,
            FuelTrimVerdict.NOT_APPLICABLE,
        )
        noVerdict.forEach { v ->
            assertNull(
                "verdict $v must not be compared",
                BeforeAfter.compareTrim(
                    trim("b", 1000L, MeasurePhase.BEFORE, verdict = v),
                    trim("a", 2000L, MeasurePhase.AFTER),
                ),
            )
            assertNull(
                "verdict $v must not be compared",
                BeforeAfter.compareTrim(
                    trim("b", 1000L, MeasurePhase.BEFORE),
                    trim("a", 2000L, MeasurePhase.AFTER, verdict = v),
                ),
            )
        }
    }

    @Test fun a_missing_cell_after_the_repair_gives_no_result() {
        val before = trim("b", 1000L, MeasurePhase.BEFORE)
        val after = trim(
            "a", 2000L, MeasurePhase.AFTER,
            banks = listOf(BankTrim(2, TrimStep.IDLE, 1f, 1f, 2f, 12, TrimSeverity.NORMAL)),
        )
        assertNull(BeforeAfter.compareTrim(before, after))
    }

    @Test fun a_cell_without_a_value_gives_no_result() {
        val before = trim(
            "b", 1000L, MeasurePhase.BEFORE,
            banks = listOf(BankTrim(1, TrimStep.IDLE, null, null, null, 12, TrimSeverity.NORMAL)),
        )
        assertNull(BeforeAfter.compareTrim(before, trim("a", 2000L, MeasurePhase.AFTER)))
    }

    @Test fun the_cell_with_the_largest_absolute_total_is_chosen() {
        val banks = listOf(
            BankTrim(1, TrimStep.IDLE, 3f, 3f, 6f, 12, TrimSeverity.NORMAL),
            BankTrim(1, TrimStep.CRUISE, 9f, 9f, 18f, 12, TrimSeverity.PROBLEM),
            BankTrim(2, TrimStep.IDLE, 2f, 2f, 4f, 12, TrimSeverity.NORMAL),
        )
        val before = trim("b", 1000L, MeasurePhase.BEFORE, banks = banks)
        val after = trim(
            "a", 2000L, MeasurePhase.AFTER,
            banks = listOf(BankTrim(1, TrimStep.CRUISE, 2f, 2f, 4f, 12, TrimSeverity.NORMAL)),
        )
        val c = BeforeAfter.compareTrim(before, after)!!
        assertEquals(1, c.bank)
        assertEquals(TrimStep.CRUISE, c.step)
        assertEquals(18f, c.beforeTotal, 0.001f)
    }

    @Test fun a_tie_prefers_the_first_bank_and_then_the_idle_step() {
        val banks = listOf(
            BankTrim(2, TrimStep.IDLE, 5f, 5f, 10f, 12, TrimSeverity.ATTENTION),
            BankTrim(1, TrimStep.CRUISE, 5f, 5f, 10f, 12, TrimSeverity.ATTENTION),
            BankTrim(1, TrimStep.IDLE, 5f, 5f, 10f, 12, TrimSeverity.ATTENTION),
        )
        val before = trim("b", 1000L, MeasurePhase.BEFORE, banks = banks)
        val after = trim(
            "a", 2000L, MeasurePhase.AFTER,
            banks = listOf(
                BankTrim(1, TrimStep.IDLE, 1f, 1f, 2f, 12, TrimSeverity.NORMAL),
                BankTrim(1, TrimStep.CRUISE, 1f, 1f, 2f, 12, TrimSeverity.NORMAL),
                BankTrim(2, TrimStep.IDLE, 1f, 1f, 2f, 12, TrimSeverity.NORMAL),
            ),
        )
        val c = BeforeAfter.compareTrim(before, after)!!
        assertEquals(1, c.bank)
        assertEquals(TrimStep.IDLE, c.step)
    }

    // ------------------------------------------------------ مقارنة البطارية

    @Test fun a_manual_value_is_not_compared_with_a_device_value() {
        val before = battery("b", 1000L, MeasurePhase.BEFORE, crankingManual = true)
        val after = battery("a", 2000L, MeasurePhase.AFTER, crankingManual = false)
        val c = BeforeAfter.compareBattery(before, after)!!
        // سطر التقليب يسقط (المصدر مختلف)، ويبقى سطر التشغيل وحده
        assertEquals(1, c.rows.size)
        assertEquals(BatteryMetric.RUNNING, c.rows[0].metric)
    }

    @Test fun the_resting_voltage_is_never_compared() {
        val before = battery("b", 1000L, MeasurePhase.BEFORE, resting = 12.1f, cranking = null)
        val after = battery("a", 2000L, MeasurePhase.AFTER, resting = 12.9f, cranking = null)
        val c = BeforeAfter.compareBattery(before, after)!!
        assertEquals(1, c.rows.size)
        assertEquals(BatteryMetric.RUNNING, c.rows[0].metric)
    }

    @Test fun when_every_row_falls_out_there_is_no_comparison() {
        val before = battery("b", 1000L, MeasurePhase.BEFORE, cranking = null, running = null, runningFast = null)
        val after = battery("a", 2000L, MeasurePhase.AFTER, cranking = null, running = null, runningFast = null)
        assertNull(BeforeAfter.compareBattery(before, after))
    }

    @Test fun the_rating_of_each_side_comes_from_the_battery_judge() {
        val before = battery("b", 1000L, MeasurePhase.BEFORE, running = 12.5f, cranking = null)
        val after = battery("a", 2000L, MeasurePhase.AFTER, running = 14f, cranking = null)
        val c = BeforeAfter.compareBattery(before, after)!!
        assertEquals(1, c.rows.size)
        assertEquals(BatteryRating.BAD, c.rows[0].beforeRating)
        assertEquals(BatteryRating.GOOD, c.rows[0].afterRating)
    }

    @Test fun the_running_fast_row_is_compared_when_both_sides_have_it() {
        val before = battery("b", 1000L, MeasurePhase.BEFORE, runningFast = 13.6f)
        val after = battery("a", 2000L, MeasurePhase.AFTER, runningFast = 13.9f)
        val c = BeforeAfter.compareBattery(before, after)!!
        assertTrue(c.rows.any { it.metric == BatteryMetric.RUNNING_FAST })
    }
}
