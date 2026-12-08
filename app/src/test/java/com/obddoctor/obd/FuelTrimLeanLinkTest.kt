package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** ربط P0171/P0174 بتعديل الوقود الموجب العالي في البنك المطابق. */
class FuelTrimLeanLinkTest {

    private fun bank(b: Int, step: TrimStep, total: Float?) = BankTrim(
        bank = b,
        step = step,
        stft = total?.div(2f),
        ltft = total?.div(2f),
        total = total,
        samples = 12,
        severity = if (total == null) TrimSeverity.NORMAL else FuelTrimAnalysis.severityOf(total),
    )

    @Test fun p0171_with_high_positive_trim_is_linked_to_bank1() {
        val banks = listOf(bank(1, TrimStep.IDLE, 18f), bank(1, TrimStep.CRUISE, 4f))
        val links = FuelTrimAnalysis.leanCodeLinks(banks, listOf("P0171"))
        assertEquals(1, links.size)
        assertEquals("P0171", links[0].code)
        assertEquals(1, links[0].bank)
        assertEquals(18f, links[0].totalPct, 0.001f)
    }

    @Test fun idle_bad_improving_with_speed_points_to_vacuum_leak() {
        val banks = listOf(bank(1, TrimStep.IDLE, 18f), bank(1, TrimStep.CRUISE, 4f))
        val l = FuelTrimAnalysis.leanCodeLinks(banks, listOf("P0171")).single()
        assertEquals(TrimCauseId.VACUUM_LEAK, l.pattern)
    }

    @Test fun positive_in_both_steps_without_improvement_points_to_weak_fuel() {
        val banks = listOf(bank(1, TrimStep.IDLE, 16f), bank(1, TrimStep.CRUISE, 15f))
        val l = FuelTrimAnalysis.leanCodeLinks(banks, listOf("P0171")).single()
        assertEquals(TrimCauseId.WEAK_FUEL, l.pattern)
    }

    @Test fun unclear_pattern_still_links_without_a_pattern_hint() {
        // موجب عالٍ في السرعة الثابتة فقط: نربط بالكود لكن لا نرجّح سبباً
        val banks = listOf(bank(1, TrimStep.IDLE, 2f), bank(1, TrimStep.CRUISE, 14f))
        val l = FuelTrimAnalysis.leanCodeLinks(banks, listOf("P0171")).single()
        assertNull(l.pattern)
    }

    @Test fun p0174_uses_bank2_not_bank1() {
        val banks = listOf(
            bank(1, TrimStep.IDLE, 18f), bank(1, TrimStep.CRUISE, 17f),
            bank(2, TrimStep.IDLE, 1f), bank(2, TrimStep.CRUISE, 2f),
        )
        // البنك 2 طبيعي: لا ربط لـ P0174 ولو كان البنك 1 مرتفعاً
        assertTrue(FuelTrimAnalysis.leanCodeLinks(banks, listOf("P0174")).isEmpty())
    }

    @Test fun both_codes_link_each_to_its_own_bank() {
        val banks = listOf(
            bank(1, TrimStep.IDLE, 12f), bank(1, TrimStep.CRUISE, 11f),
            bank(2, TrimStep.IDLE, 22f), bank(2, TrimStep.CRUISE, 21f),
        )
        val links = FuelTrimAnalysis.leanCodeLinks(banks, listOf("P0174", "P0171"))
        assertEquals(listOf("P0171", "P0174"), links.map { it.code })
        assertEquals(12f, links[0].totalPct, 0.001f)
        assertEquals(22f, links[1].totalPct, 0.001f)
    }

    @Test fun code_with_normal_trim_is_not_linked() {
        val banks = listOf(bank(1, TrimStep.IDLE, 3f), bank(1, TrimStep.CRUISE, 2f))
        assertTrue(FuelTrimAnalysis.leanCodeLinks(banks, listOf("P0171")).isEmpty())
    }

    @Test fun high_negative_trim_is_not_linked_to_a_lean_code() {
        val banks = listOf(bank(1, TrimStep.IDLE, -18f), bank(1, TrimStep.CRUISE, -16f))
        assertTrue(FuelTrimAnalysis.leanCodeLinks(banks, listOf("P0171")).isEmpty())
    }

    @Test fun high_positive_trim_without_the_code_is_not_linked() {
        val banks = listOf(bank(1, TrimStep.IDLE, 18f), bank(1, TrimStep.CRUISE, 17f))
        assertTrue(FuelTrimAnalysis.leanCodeLinks(banks, listOf("P0420")).isEmpty())
        assertTrue(FuelTrimAnalysis.leanCodeLinks(banks, emptyList()).isEmpty())
    }

    @Test fun threshold_is_inclusive() {
        val at = listOf(bank(1, TrimStep.IDLE, FuelTrimConfig.LEAN_CODE_TRIM_MIN), bank(1, TrimStep.CRUISE, 0f))
        assertEquals(1, FuelTrimAnalysis.leanCodeLinks(at, listOf("P0171")).size)
        val below = listOf(bank(1, TrimStep.IDLE, 9.9f), bank(1, TrimStep.CRUISE, 0f))
        assertTrue(FuelTrimAnalysis.leanCodeLinks(below, listOf("P0171")).isEmpty())
    }

    @Test fun bank_without_measurements_is_never_judged() {
        // سيارة بنك واحد ردّت بـ P0174: لا قياس للبنك 2 فلا ربط
        val banks = listOf(bank(1, TrimStep.IDLE, 20f), bank(1, TrimStep.CRUISE, 19f))
        assertTrue(FuelTrimAnalysis.leanCodeLinks(banks, listOf("P0174")).isEmpty())
    }

    @Test fun code_matching_ignores_case_and_whitespace() {
        val banks = listOf(bank(1, TrimStep.IDLE, 18f), bank(1, TrimStep.CRUISE, 17f))
        assertEquals(1, FuelTrimAnalysis.leanCodeLinks(banks, listOf(" p0171 ")).size)
    }
}
