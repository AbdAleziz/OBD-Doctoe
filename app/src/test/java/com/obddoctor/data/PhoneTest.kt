package com.obddoctor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** تطبيع أرقام الهواتف لمشاركة واتساب. */
class PhoneTest {

    @Test fun an_iraqi_local_number_becomes_international() {
        assertEquals("9647701234567", Phone.international("07701234567"))
        assertEquals("9647701234567", Phone.international("+964 770 123 4567"))
        assertEquals("9647701234567", Phone.international("009647701234567"))
    }

    @Test fun arabic_digits_are_understood() {
        assertEquals("9647701234567", Phone.international("٠٧٧٠١٢٣٤٥٦٧"))
    }

    @Test fun a_number_without_digits_gives_nothing() {
        assertEquals("", Phone.international(""))
        assertEquals("", Phone.international("لا يوجد"))
        assertNull(Phone.waLink(""))
    }

    @Test fun the_whatsapp_link_uses_the_international_form() {
        assertEquals("https://wa.me/9647701234567", Phone.waLink("07701234567"))
    }

    @Test fun the_link_without_text_stays_exactly_the_same() {
        assertEquals("https://wa.me/9647701234567", Phone.waLink("07701234567"))
        assertEquals("https://wa.me/9647701234567", Phone.waLink("07701234567", null))
    }

    @Test fun a_link_with_text_carries_the_encoded_text() {
        val link = Phone.waLink("07701234567", "السلام عليكم\nنوصي بالفحص")!!
        assertTrue(link.startsWith("https://wa.me/9647701234567?text="))
        assertTrue(link.contains("%0A"))
        assertFalse(link.contains("+"))
        assertFalse(link.contains(" "))
    }

    @Test fun emoji_and_arabic_survive_the_encoding() {
        val link = Phone.waLink("07701234567", "🟢 سيارتك بحالة جيدة")!!
        assertTrue(link.contains("%F0%9F%9F%A2"))
        assertFalse(link.contains(" "))
    }

    @Test fun a_too_long_link_is_refused() {
        assertNull(Phone.waLink("07701234567", "x".repeat(3000)))
    }
}
