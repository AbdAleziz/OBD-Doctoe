package com.obddoctor.obd

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** اختبارات البحث العربي في قاعدة الأكواد. */
class ArabicSearchTest {

    @Before fun reset() = DtcDb.resetForTesting()
    @After fun cleanup() = DtcDb.resetForTesting()

    private fun loadReal() = DtcDb.load(TestAssets::open)

    @Test fun normalisation_removes_shaping_and_unifies_letter_forms() {
        assertEquals(normalizeAr("أوكسجين"), normalizeAr("اوكسجين"))
        assertEquals(normalizeAr("أوكسجين"), normalizeAr("اوكسجين"))
        assertEquals(normalizeAr("كتلايزر"), normalizeAr("كتلايزر"))
        assertEquals(normalizeAr("مخطاء"), normalizeAr("مخطاء"))
        assertEquals(normalizeAr("صمام"), normalizeAr("صمّام"))
        assertEquals("P0420", normalizeAr("P0420"))
    }

    @Test fun arabic_words_find_arabic_descriptions() {
        loadReal()
        val hits = DtcDb.search("اوكسجين")
        assertTrue("no arabic hit for أوكسجين", hits.isNotEmpty())
        assertTrue(hits.any { it.first == "P0130" })
        val p0130 = DtcDb.find("P0130")!!
        assertTrue(p0130.translated)
        assertTrue(normalizeAr(p0130.title).contains("اوكسجين"))
    }

    @Test fun search_ignores_diacritics_and_hamza_in_the_query() {
        loadReal()
        val plain = DtcDb.search("كتلايزر")
        val marked = DtcDb.search("كتلايزر")
        assertEquals(plain.map { it.first }, marked.map { it.first })
        assertTrue(plain.isNotEmpty())
    }

    @Test fun maker_filter_keeps_only_codes_of_that_maker() {
        loadReal()
        val toyota = DtcDb.search("", null, "Toyota")
        assertTrue(toyota.isNotEmpty())
        assertTrue(toyota.all { (_, info) -> info.makers.contains("Toyota") })
        val kia = DtcDb.search("", null, "Kia")
        assertTrue(kia.isNotEmpty())
        assertTrue(kia.none { (_, info) -> info.makers.contains("Toyota") })
    }

    @Test fun arabic_file_has_no_duplicate_codes_and_valid_severities() {
        val rows = TestAssets.lines("dtc/ar.tsv")
        val seen = HashSet<String>()
        rows.forEach { line ->
            val c = line.split('\t')
            assertTrue("bad ar.tsv line: " + line, c.size >= 4)
            assertTrue("bad severity in: " + line, c[1] in listOf("H", "M", "L"))
            assertTrue("duplicate arabic code " + c[0], seen.add(c[0]))
        }
        assertTrue("arabic coverage should be wide", rows.size >= 500)
    }

    @Test fun every_arabic_code_exists_in_the_imported_database() {
        val generic = TestAssets.lines("dtc/generic.tsv").map { it.substringBefore('\t') }.toSet()
        val specific = TestAssets.lines("dtc/specific.tsv").map { it.substringBefore('\t') }.toSet()
        val known = generic + specific
        val missing = TestAssets.lines("dtc/ar.tsv")
            .map { it.substringBefore('\t') }
            .filter { it !in known }
        assertTrue("arabic codes missing from the database: " + missing.take(5), missing.isEmpty())
    }

    @Test fun arabic_counter_reflects_the_file_and_the_hand_written_codes() {
        loadReal()
        val arRows = TestAssets.lines("dtc/ar.tsv").size
        assertTrue(DtcDb.arabicCount >= arRows)
        assertNotNull(DtcDb.find("P0420"))
        assertTrue(DtcDb.find("P0420")!!.translated)
    }
}
