package com.obddoctor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** البحث في سجل السيارات: اسم السيارة والزبون والهيكل والهاتف ورقم اللوحة. */
class VehicleFilterTest {

    private fun car(
        plate: String = "",
        customer: String = "",
        phone: String = "",
        vin: String = "4T1BF1FK5JU000000",
        title: String = "Toyota Camry",
    ) = VehicleProfile(
        vin = vin,
        title = title,
        customerName = customer,
        customerPhone = phone,
        plate = plate,
    )

    @Test fun plate_matches_ignoring_spaces_and_dashes() {
        val v = car(plate = "بغداد 12 345 أ")
        assertTrue(v.matches("12345", FILTER_ALL))
        assertTrue(v.matches("12-345", FILTER_ALL))
        assertTrue(v.matches("345", FILTER_ALL))
    }

    @Test fun plate_matches_arabic_indic_digits_in_query_or_plate() {
        assertTrue(car(plate = "12345").matches("١٢٣٤٥", FILTER_ALL))
        assertTrue(car(plate = "١٢٣٤٥").matches("12345", FILTER_ALL))
    }

    @Test fun plate_letters_are_normalized() {
        // أ و ا صورة واحدة بعد التطبيع
        assertTrue(car(plate = "12345 أ").matches("12345 ا", FILTER_ALL))
    }

    @Test fun latin_plate_is_case_insensitive() {
        assertTrue(car(plate = "ABC-123").matches("abc123", FILTER_ALL))
    }

    @Test fun non_matching_plate_is_not_found() {
        assertFalse(car(plate = "12345").matches("99999", FILTER_ALL))
    }

    @Test fun punctuation_only_query_does_not_match_everything() {
        // لا يتحوّل «-» أو «.» إلى نص فارغ فيطابق كل لوحة
        assertFalse(car(plate = "12345").matches("--", FILTER_ALL))
    }

    @Test fun empty_plate_never_matches_a_plate_query() {
        assertFalse(car(plate = "").matches("12345", FILTER_ALL))
    }

    @Test fun customer_name_search_still_works() {
        assertTrue(car(customer = "أحمد علي").matches("احمد", FILTER_ALL))
    }

    @Test fun phone_search_still_works() {
        assertTrue(car(phone = "07701234567").matches("0770", FILTER_ALL))
    }

    @Test fun blank_query_matches_all_and_status_filter_still_applies() {
        val v = car()
        assertTrue(v.matches("", FILTER_ALL))
        assertFalse(v.matches("", JobStatus.REPAIRED.key))
    }

    @Test fun compact_plate_is_pure_alnum() {
        assertEquals("12345ا", compactPlate("١٢-٣٤ 5 أ"))
    }
}
