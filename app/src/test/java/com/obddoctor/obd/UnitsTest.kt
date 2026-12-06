package com.obddoctor.obd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** اختبارات تحويل الوحدات: القيم الأصلية لا تتغير، والعرض فقط هو ما يُحوَّل. */
class UnitsTest {

    private val metric = UnitPrefs()
    private val imperial = UnitPrefs().all(UnitSet.IMPERIAL)

    @Test fun `speed converts from km per hour to mph for display only`() {
        // القيمة الأصلية تبقى كما هي، والعرض وحده هو ما يُحوَّل
        assertEquals(100f, Units.convert(100f, Dimension.SPEED, metric), 0.001f)
        assertEquals(62.1371f, Units.convert(100f, Dimension.SPEED, imperial), 0.01f)
    }

    @Test fun `temperature converts to fahrenheit`() {
        assertEquals(0f, Units.convert(0f, Dimension.TEMPERATURE, metric), 0.001f)
        assertEquals(32f, Units.convert(0f, Dimension.TEMPERATURE, imperial), 0.001f)
        assertEquals(212f, Units.convert(100f, Dimension.TEMPERATURE, imperial), 0.001f)
    }

    @Test fun `pressure converts to psi`() {
        assertEquals(100f, Units.convert(100f, Dimension.PRESSURE, metric), 0.001f)
        assertEquals(14.5038f, Units.convert(100f, Dimension.PRESSURE, imperial), 0.01f)
    }

    @Test fun `fuel consumption converts to mpg`() {
        assertEquals(8f, Units.convert(8f, Dimension.FUEL_PER_DISTANCE, metric), 0.001f)
        // 8 لتر لكل 100 كم = 29.4 ميل في الغالون تقريباً
        assertEquals(29.4f, Units.convert(8f, Dimension.FUEL_PER_DISTANCE, imperial), 0.05f)
    }

    @Test fun `volume converts to gallons`() {
        assertEquals(10f, Units.convert(10f, Dimension.VOLUME, metric), 0.001f)
        assertEquals(2.64172f, Units.convert(10f, Dimension.VOLUME, imperial), 0.001f)
    }

    @Test fun `each dimension keeps its own choice`() {
        val mixed = metric.with(Dimension.TEMPERATURE, UnitSet.IMPERIAL)
        assertEquals(UnitSet.IMPERIAL, mixed.forDimension(Dimension.TEMPERATURE))
        assertEquals(UnitSet.METRIC, mixed.forDimension(Dimension.SPEED))
        assertEquals(UnitSet.METRIC, mixed.forDimension(Dimension.FUEL_PER_DISTANCE))
    }

    @Test fun `dimensionless measurements are never converted`() {
        assertEquals(2500f, Units.convert(2500f, Dimension.NONE, imperial), 0.001f)
        assertEquals("rpm", Units.unit(Dimension.NONE, imperial, "rpm"))
    }

    @Test fun `unit labels follow the choice`() {
        assertEquals("km/h", Units.unit(Dimension.SPEED, metric))
        assertEquals("mph", Units.unit(Dimension.SPEED, imperial))
        assertEquals("°C", Units.unit(Dimension.TEMPERATURE, metric))
        assertEquals("°F", Units.unit(Dimension.TEMPERATURE, imperial))
        assertEquals("psi", Units.unit(Dimension.PRESSURE, imperial))
        assertEquals("mpg", Units.unit(Dimension.FUEL_PER_DISTANCE, imperial))
        assertEquals("gal", Units.unit(Dimension.VOLUME, imperial))
    }

    @Test fun `native temperature round trip`() {
        val shown = Units.convert(105f, Dimension.TEMPERATURE, imperial)
        assertEquals(105f, Units.toNativeTemperature(shown, imperial), 0.01f)
        assertEquals(105f, Units.toNativeTemperature(105f, metric), 0.001f)
    }

    @Test fun `prefs encode and decode`() {
        val p = UnitPrefs(speed = UnitSet.IMPERIAL, temperature = UnitSet.METRIC)
        val decoded = UnitPrefs.decode(p.encode())
        assertNotNull(decoded)
        assertEquals(p, decoded)
    }

    @Test fun `broken prefs are rejected instead of guessed`() {
        assertNull(UnitPrefs.decode(null))
        assertNull(UnitPrefs.decode(""))
        assertNull(UnitPrefs.decode("MI"))
    }
}
