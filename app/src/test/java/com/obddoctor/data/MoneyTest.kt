package com.obddoctor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** اختبارات قراءة المبالغ وكتابتها (JVM صرفة). */
class MoneyTest {

    private fun ok(input: String, currency: Currency): Long {
        val r = Money.parse(input, currency)
        assertTrue("expected valid: " + input, r is MoneyParse.Ok)
        return (r as MoneyParse.Ok).amount
    }

    private fun err(input: String, currency: Currency): MoneyError {
        val r = Money.parse(input, currency)
        assertTrue("expected invalid: " + input, r is MoneyParse.Invalid)
        return (r as MoneyParse.Invalid).error
    }

    @Test fun plain_digits_are_read_in_minor_units() {
        assertEquals(12500L, ok("12500", Currency.IQD))
        assertEquals(0L, ok("0", Currency.IQD))
    }

    @Test fun thousands_separators_are_accepted() {
        assertEquals(12500L, ok("12,500", Currency.IQD))
        assertEquals(12500L, ok("12٬500", Currency.IQD))
        assertEquals(12500L, ok(" 12 500 ", Currency.IQD))
    }

    @Test fun arabic_indic_digits_are_converted_to_latin() {
        assertEquals(12500L, ok("١٢٥٠٠", Currency.IQD))
        assertEquals(7701234567L, ok("٧٧٠١٢٣٤٥٦٧", Currency.IQD))
    }

    @Test fun fractions_are_allowed_only_up_to_the_currency_decimals() {
        assertEquals(1250L, ok("12.50", Currency.USD))
        assertEquals(1250L, ok("12.5", Currency.USD))
        assertEquals(1250L, ok("١٢٫٥", Currency.USD))
        assertEquals(MoneyError.TOO_MANY_DECIMALS, err("12.50", Currency.IQD))
        assertEquals(MoneyError.TOO_MANY_DECIMALS, err("12.505", Currency.USD))
    }

    @Test fun invalid_input_is_rejected_and_never_becomes_zero() {
        assertEquals(MoneyError.EMPTY, err("", Currency.IQD))
        assertEquals(MoneyError.EMPTY, err("   ", Currency.IQD))
        assertEquals(MoneyError.NOT_A_NUMBER, err("abc", Currency.IQD))
        assertEquals(MoneyError.NOT_A_NUMBER, err("1.2.3", Currency.IQD))
        assertEquals(MoneyError.NEGATIVE, err("-5", Currency.IQD))
        assertEquals(MoneyError.NEGATIVE, err("-0.5", Currency.USD))
    }

    @Test fun amounts_above_the_cap_are_refused() {
        assertEquals(MoneyError.TOO_LARGE, err("999999999999999", Currency.IQD))
    }

    @Test fun amounts_are_formatted_with_latin_digits() {
        assertEquals("12,500", Money.format(12500L, Currency.IQD))
        assertEquals("500", Money.format(500L, Currency.IQD))
        assertEquals("12.50", Money.format(1250L, Currency.USD))
        assertEquals("0.05", Money.format(5L, Currency.USD))
        assertEquals("12500", Money.formatPlain(12500L, Currency.IQD))
    }
}
