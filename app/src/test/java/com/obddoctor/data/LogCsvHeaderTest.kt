package com.obddoctor.data

import com.obddoctor.obd.Pid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogCsvHeaderTest {
    /** رأس الـ CSV يجب أن يبقى ASCII: Excel يفتح UTF-8 بلا BOM كأنه ANSI فيشوّه «°C». */
    @Test fun header_is_pure_ascii_for_every_sensor() {
        val h = LogCsv.header(Pid.entries.toList())
        assertTrue("header has non-ASCII characters: $h", h.all { it.code < 128 })
    }

    @Test fun degree_units_are_spelled_out() {
        assertEquals("elapsed_s,clock,COOLANT degC,TIMING deg", LogCsv.header(listOf(Pid.COOLANT, Pid.TIMING)))
    }
}
