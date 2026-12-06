package com.obddoctor.obd

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

class VinDecoderTest {

    @Before fun reset() = VinDecoder.resetForTesting()
    @After fun cleanup() = VinDecoder.resetForTesting()

    @Test fun `VIN shape validation`() {
        assertTrue(VinDecoder.isValid("4T1BF1FK5JU000000"))
        assertFalse("16 chars", VinDecoder.isValid("4T1BF1FK5JU00000"))
        assertFalse("18 chars", VinDecoder.isValid("4T1BF1FK5JU0000000"))
        assertFalse("letter I is not allowed", VinDecoder.isValid("4T1BF1FK5JU00000I"))
        assertFalse("letter O is not allowed", VinDecoder.isValid("4T1BF1FK5JU00000O"))
        assertFalse("letter Q is not allowed", VinDecoder.isValid("4T1BF1FK5JU00000Q"))
        assertFalse("lowercase", VinDecoder.isValid("4t1bf1fk5ju000000"))
        assertFalse("empty", VinDecoder.isValid(""))
    }

    @Test fun `offline decode of a North American Toyota`() {
        val c = VinDecoder.decodeOffline("4T1BF1FK5JU000000")
        assertEquals("Toyota", c.make)
        assertEquals("USA", c.country)
        assertEquals(2018, c.year)
        assertFalse(c.online)
    }

    @Test fun `model year 2003 is separated from 2033 using position 7`() {
        // الخانة 10 = '3' والخانة 7 رقم (أمريكا الشمالية) = 2003، لا 2033
        val c = VinDecoder.decodeOffline("1HGCM82633A004352")
        assertEquals("Honda", c.make)
        assertEquals(2003, c.year)
    }

    @Test fun `non North American years prefer the newer cycle but never the future`() {
        assertEquals(2010, VinDecoder.decodeOffline("JTDKN3DU0A0123456").year)   // 'A' = 2010
        assertEquals(2006, VinDecoder.decodeOffline("WVWZZZ1KZ6W000000").year)   // '6' = 2006 لا 2036
    }

    @Test fun `country comes from the first characters`() {
        assertEquals("Germany", VinDecoder.decodeOffline("WVWZZZ1KZ6W000000").country)
        assertEquals("Japan", VinDecoder.decodeOffline("JTDKN3DU0A0123456").country)
        assertEquals("South Korea", VinDecoder.decodeOffline("KMHCT4AE8EU000000").country)
    }

    @Test fun `extended WMI table is used only after loading`() {
        val vin = "1B4GP45G9PB123456"                  // 1B4 ليس في الجدول المدمج
        assertNull(VinDecoder.decodeOffline(vin).make)
        val before = VinDecoder.wmiCount
        VinDecoder.load(TestAssets::open)
        assertEquals("Chrysler", VinDecoder.decodeOffline(vin).make)
        assertTrue(VinDecoder.wmiCount > before + 1000)
    }

    @Test fun `built in table wins over the extended file`() {
        VinDecoder.load(TestAssets::open)
        assertEquals("Toyota", VinDecoder.decodeOffline("4T1BF1FK5JU000000").make)
    }

    @Test fun `unreadable asset keeps the built in table working`() {
        VinDecoder.load { throw IOException("assets missing") }
        assertEquals("Toyota", VinDecoder.decodeOffline("4T1BF1FK5JU000000").make)
        assertNull(VinDecoder.decodeOffline("1B4GP45G9PB123456").make)
    }

    @Test fun `title shows make model and year`() {
        val c = CarInfo(vin = "X", make = "Toyota", model = "Camry", year = 2018)
        assertEquals("Toyota Camry 2018", c.title)
        assertEquals("VIN123", CarInfo(vin = "VIN123").title)
    }
}
