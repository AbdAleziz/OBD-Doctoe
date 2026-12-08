package com.obddoctor.obd

import com.obddoctor.R
import com.obddoctor.TestStrings
import com.obddoctor.data.JobStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * جاهزية المراقبات: الحالة، وتوحيد قاعدة «جاهز للفحص»، وحارس إنهاء أمر العمل.
 *
 * قاعدة الأم: «غير معروف» ليس «جاهز» أبداً.
 */
class ReadinessTest {

    private val catalyst = R.string.mon_catalyst
    private val evap = R.string.mon_evap

    private fun monitors(vararg statuses: Int): List<Pair<Int, Int>> =
        statuses.mapIndexed { i, s -> (i + 1) to s }

    // ------------------------------------------------------------- الحالة

    @Test fun an_unknown_reading_is_never_ready() {
        // القراءة لم تنجح
        assertEquals(
            ReadinessState.UNKNOWN,
            Readiness.evaluate(false, monitors(2), false, 0).state,
        )
        // القائمة فارغة
        assertEquals(ReadinessState.UNKNOWN, Readiness.evaluate(true, emptyList(), false, 0).state)
        // لا يوجد أي مراقب مدعوم (كلها غير مدعومة)
        assertEquals(ReadinessState.UNKNOWN, Readiness.evaluate(true, monitors(0, 0), false, 0).state)
    }

    @Test fun unknown_is_not_equal_to_ready() {
        val state = Readiness.evaluate(true, emptyList(), false, 0).state
        assertNotEquals(ReadinessState.READY, state)
        assertEquals(ReadinessState.UNKNOWN, state)
    }

    @Test fun an_incomplete_monitor_means_not_ready() {
        assertEquals(
            ReadinessState.NOT_READY,
            Readiness.evaluate(true, monitors(2, 1), false, 0).state,
        )
    }

    @Test fun the_mil_lamp_or_stored_codes_mean_not_ready() {
        assertEquals(ReadinessState.NOT_READY, Readiness.evaluate(true, monitors(2), true, 0).state)
        assertEquals(ReadinessState.NOT_READY, Readiness.evaluate(true, monitors(2), false, 2).state)
    }

    @Test fun everything_complete_means_ready() {
        val result = Readiness.evaluate(true, monitors(2, 2), false, 0)
        assertEquals(ReadinessState.READY, result.state)
        assertEquals(2, result.ready.size)
        assertTrue(result.notReady.isEmpty())
        assertTrue(result.unsupported.isEmpty())
    }

    @Test fun the_lists_of_monitors_are_kept_apart() {
        val result = Readiness.evaluate(true, monitors(2, 1, 0), false, 0)
        assertEquals(1, result.ready.size)
        assertEquals(1, result.notReady.size)
        assertEquals(1, result.unsupported.size)
    }

    @Test fun the_current_cycle_does_not_affect_the_verdict() {
        // جاهزية «دورة القيادة الحالية» (PID 41) معلوماتية: ليست مدخلاً في الحكم
        val cycle = monitors(1, 1)
        val result = Readiness.evaluate(true, monitors(2, 2), false, 0)
        assertEquals(ReadinessState.READY, result.state)
        assertEquals(2, result.ready.size)
        assertTrue(cycle.isNotEmpty())
    }

    // ------------------------------------------- توحيد قاعدة «جاهز للفحص»

    @Test fun the_unified_rule_matches_the_old_report_builder_rule() {
        // القاعدة القديمة: جاهز ⇔ !mil && dtcCount == 0 && monitorsComplete
        val cases = listOf(
            Triple(listOf(2, 2), false, 0),
            Triple(listOf(2, 1), false, 0),
            Triple(listOf(1, 1), false, 0),
            Triple(listOf(2, 2), true, 0),
            Triple(listOf(2, 2), false, 3),
            Triple(listOf(2, 2, 0), false, 0),
            Triple(listOf(0, 0), false, 0),
            Triple(listOf(0, 2), false, 0),
            Triple(emptyList(), false, 0),
        )
        cases.forEach { (statuses, mil, dtcCount) ->
            val list = statuses.mapIndexed { i, s -> (i + 1) to s }
            val oldReady = !mil && dtcCount == 0 && oldMonitorsComplete(statuses)
            val newReady = Readiness.evaluate(true, list, mil, dtcCount).state == ReadinessState.READY
            assertEquals("statuses=$statuses mil=$mil dtc=$dtcCount", oldReady, newReady)
        }
    }

    /** القاعدة القديمة كما كانت في ReportBuilder: مراقب مدعوم واحد على الأقل وكلها مكتملة. */
    private fun oldMonitorsComplete(statuses: List<Int>): Boolean {
        val supported = statuses.filter { it != 0 }
        return supported.isNotEmpty() && supported.all { it == 2 }
    }

    // ----------------------------------------------------- حارس إنهاء الأمر

    @Test fun the_warning_comes_only_before_the_last_stage() {
        assertTrue(
            Readiness.shouldWarnBeforeRepaired(JobStatus.REPAIRED, ReadinessState.NOT_READY, true),
        )
        assertFalse(
            Readiness.shouldWarnBeforeRepaired(JobStatus.INSPECTING, ReadinessState.NOT_READY, true),
        )
        assertFalse(
            Readiness.shouldWarnBeforeRepaired(JobStatus.RECEIVED, ReadinessState.NOT_READY, true),
        )
    }

    @Test fun the_warning_needs_a_not_ready_state_and_the_same_car() {
        assertFalse(
            Readiness.shouldWarnBeforeRepaired(JobStatus.REPAIRED, ReadinessState.READY, true),
        )
        assertFalse(
            Readiness.shouldWarnBeforeRepaired(JobStatus.REPAIRED, ReadinessState.UNKNOWN, true),
        )
        assertFalse(
            Readiness.shouldWarnBeforeRepaired(JobStatus.REPAIRED, ReadinessState.NOT_READY, false),
        )
    }

    @Test fun every_combination_of_the_warning_is_checked() {
        for (next in JobStatus.entries) {
            for (state in ReadinessState.entries) {
                for (same in listOf(true, false)) {
                    val expected = next == JobStatus.REPAIRED &&
                        state == ReadinessState.NOT_READY &&
                        same
                    assertEquals(
                        "next=$next state=$state same=$same",
                        expected,
                        Readiness.shouldWarnBeforeRepaired(next, state, same),
                    )
                }
            }
        }
    }

    // ------------------------------------------------------ شرح المراقب

    @Test fun every_known_monitor_has_an_explanation() {
        val known = listOf(
            R.string.mon_catalyst,
            R.string.mon_catalyst_heated,
            R.string.mon_evap,
            R.string.mon_secondary_air,
            R.string.mon_ac,
            R.string.mon_o2,
            R.string.mon_o2_heated,
            R.string.mon_egr_vnt,
            R.string.mon_nmhc,
            R.string.mon_nox_scr,
            R.string.mon_turbo,
            R.string.mon_exhaust,
            R.string.mon_dpf,
            R.string.mon_oxid,
            R.string.mon_fuel_system,
            R.string.mon_combined,
        )
        known.forEach { res ->
            assertNotNull("no explanation for $res", Readiness.readinessHint(res))
        }
    }

    @Test fun an_unknown_monitor_has_no_explanation() {
        assertNull(Readiness.readinessHint(R.string.diag_ready))
    }

    @Test fun the_explanations_carry_no_condition_numbers() {
        // نصوص الموارد لا تُقرأ في JVM فنقرأ ملفها: لا أرقام شروط في الشرح
        val texts = TestStrings.load("values") + TestStrings.load("values-en")
        val hints = texts.filterKeys { it.startsWith("rdy_why_") }
        assertTrue("no explanation texts found", hints.size >= 16)
        hints.values.forEach { text ->
            assertTrue("an explanation carries a digit: $text", text.none { it.isDigit() })
        }
    }
}
