package com.obddoctor.obd

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.Locale

class MessagesTest {
    private lateinit var saved: Locale

    @Before fun save() { saved = Locale.getDefault() }
    @After fun restore() { Locale.setDefault(saved) }

    @Test fun picks_english_when_the_ui_language_is_english() {
        Locale.setDefault(Locale.forLanguageTag("en"))
        assertEquals("Disconnected", localized("تم قطع الاتصال", "Disconnected"))
    }

    @Test fun picks_arabic_otherwise() {
        Locale.setDefault(Locale.forLanguageTag("ar"))
        assertEquals("تم قطع الاتصال", localized("تم قطع الاتصال", "Disconnected"))
    }

    @Test fun unresponsive_device_message_follows_the_language_and_keeps_the_count() {
        Locale.setDefault(Locale.forLanguageTag("en"))
        assertEquals("The device is not responding (3 consecutive timeouts)", DeviceUnresponsiveException(3).message)
    }
}
