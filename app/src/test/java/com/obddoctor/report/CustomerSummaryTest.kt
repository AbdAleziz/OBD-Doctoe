package com.obddoctor.report

import com.obddoctor.TestStrings
import com.obddoctor.obd.BatteryRating
import com.obddoctor.obd.FuelTrimVerdict
import com.obddoctor.obd.ReadinessState
import com.obddoctor.obd.Severity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ملخص الزبون: لون الحالة وقواعد المحتوى.
 *
 * المبدأ: اللون من الحالة المحسوبة فقط، ولا يُرفع إلى أخضر أبداً.
 */
class CustomerSummaryTest {

    private val texts: Map<String, String> by lazy { TestStrings.load("values") }
    private val names: Map<Int, String> by lazy { TestStrings.names() }

    /** نصوص الموارد كما تراها الواجهة (بلا أندرويد). */
    private val resolver = TextResolver { res, args ->
        val raw = texts[names[res] ?: ""] ?: ""
        if (args.isEmpty()) raw else String.format(raw, *args)
    }

    private fun message(input: CustomerInput): String =
        CustomerSummary.message(input, CustomerSummary.evaluate(input), resolver)

    private fun code(
        system: Char = 'P',
        severity: Severity? = Severity.MEDIUM,
        title: String = "",
        pending: Boolean = false,
    ) = CustomerCode(system, severity, title, pending)

    private fun input(
        codesRead: Boolean = false,
        codes: List<CustomerCode> = emptyList(),
        remaining: List<CustomerCode> = emptyList(),
        added: List<CustomerCode> = emptyList(),
        verdict: RepairVerdict? = null,
        trimVerdict: FuelTrimVerdict? = null,
        batteryRating: BatteryRating? = null,
        readiness: ReadinessState = ReadinessState.UNKNOWN,
        customerName: String = "أبو أحمد",
        workshopName: String = "ورشة النور",
        workshopPhone: String = "07701234567",
    ) = CustomerInput(
        codesRead = codesRead,
        codes = codes,
        remaining = remaining,
        added = added,
        verdict = verdict,
        trimVerdict = trimVerdict,
        batteryRating = batteryRating,
        readiness = readiness,
        customerName = customerName,
        workshopName = workshopName,
        workshopPhone = workshopPhone,
    )

    // -------------------------------------------------------- جدول الحالة

    @Test fun no_data_at_all_is_unknown() {
        assertEquals(CustomerStatus.UNKNOWN, CustomerSummary.evaluate(CustomerInput()))
    }

    @Test fun a_high_severity_code_is_red() {
        val i = input(codesRead = true, codes = listOf(code(severity = Severity.HIGH)))
        assertEquals(CustomerStatus.RED, CustomerSummary.evaluate(i))
    }

    @Test fun a_not_fixed_verdict_with_remaining_codes_is_red() {
        val i = input(
            codesRead = true,
            codes = listOf(code()),
            remaining = listOf(code()),
            verdict = RepairVerdict.NOT_FIXED,
        )
        assertEquals(CustomerStatus.RED, CustomerSummary.evaluate(i))
    }

    @Test fun a_bad_battery_is_red() {
        assertEquals(
            CustomerStatus.RED,
            CustomerSummary.evaluate(input(codesRead = true, batteryRating = BatteryRating.BAD)),
        )
    }

    @Test fun a_problem_fuel_trim_is_red() {
        assertEquals(
            CustomerStatus.RED,
            CustomerSummary.evaluate(input(codesRead = true, trimVerdict = FuelTrimVerdict.PROBLEM)),
        )
    }

    @Test fun any_other_active_code_is_yellow() {
        assertEquals(
            CustomerStatus.YELLOW,
            CustomerSummary.evaluate(input(codesRead = true, codes = listOf(code(severity = Severity.LOW)))),
        )
    }

    @Test fun a_pending_code_is_yellow() {
        assertEquals(
            CustomerStatus.YELLOW,
            CustomerSummary.evaluate(input(codesRead = true, codes = listOf(code(pending = true)))),
        )
    }

    @Test fun a_code_that_appeared_after_the_repair_is_yellow() {
        assertEquals(
            CustomerStatus.YELLOW,
            CustomerSummary.evaluate(input(codesRead = true, added = listOf(code()))),
        )
    }

    @Test fun an_attention_fuel_trim_or_a_weak_battery_is_yellow() {
        assertEquals(
            CustomerStatus.YELLOW,
            CustomerSummary.evaluate(input(codesRead = true, trimVerdict = FuelTrimVerdict.ATTENTION)),
        )
        assertEquals(
            CustomerStatus.YELLOW,
            CustomerSummary.evaluate(input(codesRead = true, batteryRating = BatteryRating.WEAK)),
        )
    }

    @Test fun a_not_ready_readiness_is_yellow() {
        assertEquals(
            CustomerStatus.YELLOW,
            CustomerSummary.evaluate(input(codesRead = true, readiness = ReadinessState.NOT_READY)),
        )
    }

    @Test fun a_clean_car_is_green() {
        assertEquals(CustomerStatus.GREEN, CustomerSummary.evaluate(input(codesRead = true)))
        assertEquals(
            CustomerStatus.GREEN,
            CustomerSummary.evaluate(input(codesRead = true, verdict = RepairVerdict.FIXED)),
        )
        assertEquals(
            CustomerStatus.GREEN,
            CustomerSummary.evaluate(input(codesRead = true, verdict = RepairVerdict.NO_FAULTS_BEFORE)),
        )
    }

    @Test fun an_unknown_code_is_treated_as_a_middle_severity() {
        // كود غير موجود في قاعدة الأكواد: شدّته null ⇒ أصفر لا أخضر ولا أحمر
        val i = input(codesRead = true, codes = listOf(code(severity = null)))
        assertEquals(CustomerStatus.YELLOW, CustomerSummary.evaluate(i))
    }

    @Test fun green_is_impossible_when_the_codes_were_not_read() {
        assertNotEquals(CustomerStatus.GREEN, CustomerSummary.evaluate(input(codesRead = false)))
        assertNotEquals(
            CustomerStatus.GREEN,
            CustomerSummary.evaluate(input(codesRead = false, readiness = ReadinessState.READY)),
        )
    }

    @Test fun green_is_impossible_when_the_readiness_is_not_ready() {
        assertNotEquals(
            CustomerStatus.GREEN,
            CustomerSummary.evaluate(input(codesRead = true, readiness = ReadinessState.NOT_READY)),
        )
    }

    // ------------------------------------------------------ قواعد المحتوى

    @Test fun the_message_has_no_fault_code_and_no_technical_english() {
        val cases = listOf(
            input(codesRead = true),
            input(codesRead = true, codes = listOf(code(severity = Severity.HIGH))),
            input(codesRead = true, codes = listOf(code(severity = Severity.LOW))),
            input(codesRead = true, readiness = ReadinessState.NOT_READY),
            input(codesRead = true, trimVerdict = FuelTrimVerdict.PROBLEM),
            input(codesRead = true, batteryRating = BatteryRating.BAD),
            input(),
        )
        val codePattern = Regex("[PBCU][0-9A-F]{4}")
        val technical = listOf("ECU", "O2", "trim", "DTC", "PID")
        cases.forEach { i ->
            val msg = message(i)
            assertFalse("a fault code appears in: " + msg, codePattern.containsMatchIn(msg))
            technical.forEach { word ->
                assertFalse("technical word " + word + " appears in: " + msg, msg.contains(word))
            }
            assertTrue(
                "the message is too long: " + msg.length,
                msg.length <= 500,
            )
        }
    }

    @Test fun the_workshop_line_and_phone_are_removed_when_empty() {
        val msg = message(input(codesRead = true, workshopName = "", workshopPhone = ""))
        assertFalse(msg.contains("—"))
        assertFalse(msg.contains("📞"))
        // ولا نص بديل مكانهما
        assertFalse(msg.contains("ورشة"))
    }

    @Test fun an_imported_english_title_is_not_shown() {
        val i = input(codesRead = true, codes = listOf(code(title = "Misfire in cylinder 1")))
        val msg = message(i)
        assertFalse(msg.contains("Misfire"))
        assertTrue(msg.contains("المحرك"))
    }

    @Test fun a_long_arabic_title_is_not_shown() {
        val long = "عنوان عربي طويل جداً يتجاوز الأربعين حرفاً في السطر الواحد"
        val i = input(codesRead = true, codes = listOf(code(title = long)))
        val msg = message(i)
        assertFalse(msg.contains(long))
        assertTrue(msg.contains("المحرك"))
    }

    @Test fun a_short_arabic_title_is_shown() {
        val title = "احتراق عشوائي في عدة اسطوانات"
        val i = input(codesRead = true, codes = listOf(code(title = title)))
        assertTrue(message(i).contains(title))
    }

    @Test fun only_the_worst_system_is_mentioned() {
        val i = input(
            codesRead = true,
            codes = listOf(
                code(system = 'P', severity = Severity.LOW),
                code(system = 'C', severity = Severity.HIGH),
            ),
        )
        val msg = message(i)
        assertTrue(msg.contains("الفرامل"))
        assertFalse(msg.contains("المحرك"))
    }

    @Test fun the_readiness_is_mentioned_only_when_it_is_known_and_ready() {
        assertTrue(message(input(codesRead = true, readiness = ReadinessState.READY)).contains("لفحص الدولة"))
        assertFalse(message(input(codesRead = true, readiness = ReadinessState.UNKNOWN)).contains("لفحص الدولة"))
        assertFalse(message(input(codesRead = true, readiness = ReadinessState.NOT_READY)).contains("لفحص الدولة"))
    }

    @Test fun the_greeting_uses_the_customer_name_only_when_there_is_one() {
        assertTrue(message(input(codesRead = true, customerName = "أبو أحمد")).contains("أبو أحمد"))
        val anon = message(input(codesRead = true, customerName = ""))
        assertTrue(anon.startsWith("السلام عليكم،"))
    }

    @Test fun the_repaired_car_and_the_checked_car_have_two_different_bodies() {
        val repaired = message(input(codesRead = true, verdict = RepairVerdict.FIXED))
        val checked = message(input(codesRead = true, verdict = RepairVerdict.NO_FAULTS_BEFORE))
        assertTrue(repaired.contains("تم إصلاح العطل"))
        assertTrue(checked.contains("تم فحص السيارة"))
        assertFalse(repaired.contains("تم فحص السيارة"))
    }
}
