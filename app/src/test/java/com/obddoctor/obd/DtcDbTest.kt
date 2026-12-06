package com.obddoctor.obd

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.concurrent.thread

class DtcDbTest {

    @Before fun reset() = DtcDb.resetForTesting()
    @After fun cleanup() = DtcDb.resetForTesting()

    private fun loadReal() = DtcDb.load(TestAssets::open)

    @Test fun `hand written Arabic codes work before any file is loaded`() {
        assertFalse(DtcDb.loaded.value)
        val info = DtcDb.find("P0420")
        assertNotNull(info)
        assertTrue(info!!.translated)
        assertEquals(Severity.MEDIUM, info.severity)
        assertTrue(DtcDb.size > 40)
        assertNull("imported codes are unknown until loaded", DtcDb.find("B0001"))
    }

    @Test fun `loading real assets exposes every generic code`() {
        loadReal()
        assertTrue(DtcDb.loaded.value)
        val generic = TestAssets.lines("dtc/generic.tsv").map { it.substringBefore('\t') }
        val missing = generic.filter { DtcDb.find(it) == null }
        assertTrue("codes missing after load: ${missing.take(5)}", missing.isEmpty())
        assertTrue(DtcDb.size >= generic.toSet().size)
    }

    @Test fun `imported code keeps English text and a severity guess from keywords`() {
        loadReal()
        val b0001 = DtcDb.find("B0001")!!
        assertEquals("Driver Frontal Stage 1 Deployment Control", b0001.title)
        assertFalse(b0001.translated)
        assertEquals(Severity.HIGH, b0001.severity)   // كلمة deployment
    }

    @Test fun `hand written and Arabic file entries win over imported English ones`() {
        loadReal()
        assertTrue(DtcDb.find("P0420")!!.translated)          // مكتوب يدوياً
        val c0031 = DtcDb.find("C0031")!!                      // من ar.tsv
        assertTrue(c0031.translated)
        assertEquals(Severity.HIGH, c0031.severity)
        assertEquals("حساس سرعة العجلة الأمامية اليسرى", c0031.title)
    }

    @Test fun `manufacturer specific code lists every meaning`() {
        loadReal()
        val rows = TestAssets.lines("dtc/specific.tsv").map { it.split('\t') }.filter { it.size >= 3 }
        val candidate = rows.groupBy { it[0] }
            .filter { (code, v) -> v.size >= 2 && DtcDb.find(code)?.translated == false }
            .keys.firstOrNull()
        assertNotNull("test data needs a code with several makers", candidate)
        assertTrue(DtcDb.findAll(candidate!!).size >= 2)
    }

    @Test fun `search filters by system and by text`() {
        loadReal()
        val body = DtcDb.search("", 'B')
        assertTrue(body.isNotEmpty())
        assertTrue(body.all { it.first.startsWith("B") })

        assertEquals("P0420", DtcDb.search("P0420").first().first)

        val misfire = DtcDb.search("misfire")
        assertTrue(misfire.isNotEmpty())
        assertTrue(misfire.all { (code, _) ->
            DtcDb.findAll(code).any { it.title.uppercase().contains("MISFIRE") || it.makers.uppercase().contains("MISFIRE") } ||
                code.contains("MISFIRE")
        })
        assertTrue(DtcDb.search("zzzz-no-such-text").isEmpty())
    }

    @Test fun `per system counts add up to the total`() {
        loadReal()
        val sum = "PBCU".sumOf { DtcDb.countBySystem(it) }
        assertEquals(DtcDb.size, sum)
    }

    @Test fun `second load is ignored`() {
        loadReal()
        val size = DtcDb.size
        DtcDb.load { throw IOException("must not be opened again") }
        assertEquals(size, DtcDb.size)
    }

    @Test fun `unreadable assets leave the hand written codes working`() {
        val before = DtcDb.size
        DtcDb.load { throw IOException("assets missing") }
        assertTrue("loading is marked finished even on failure", DtcDb.loaded.value)
        assertEquals(before, DtcDb.size)
        assertNotNull(DtcDb.find("P0300"))
        assertNull(DtcDb.find("B0001"))
    }

    @Test fun `a broken Arabic file does not discard the imported codes`() {
        DtcDb.load { path -> if (path == "dtc/ar.tsv") throw IOException("bad") else TestAssets.open(path) }
        assertNotNull(DtcDb.find("B0001"))
        assertNull("ar.tsv-only entry is absent", DtcDb.find("C0031")?.takeIf { it.translated && it.title.startsWith("حساس سرعة") })
    }

    @Test fun `readers never see a half loaded database`() {
        // الخاصية: ما دام الكود موجوداً بـ find فيجب أن يظهر في search (القائمة المرتبة نُشرت معه، لا بعده).
        // ملاحظة: الأكواد العربية واليدوية كلها ضمن المستورد، فحجم القاعدة وحده لا يكشف النشر الجزئي.
        val violations = java.util.concurrent.CopyOnWriteArrayList<String>()
        val stop = java.util.concurrent.atomic.AtomicBoolean(false)
        val reader = thread {
            while (!stop.get()) {
                if (DtcDb.find("B0001") != null && DtcDb.search("B0001").none { it.first == "B0001" }) {
                    violations += "find() sees B0001 but search() does not"
                }
            }
        }
        loadReal()
        stop.set(true)
        reader.join(2000)
        assertTrue(violations.toString(), violations.isEmpty())
        assertTrue(DtcDb.search("B0001").any { it.first == "B0001" })
    }

    /** DbPage يستعمل رمز العطل مفتاحاً في LazyColumn: أي تكرار في نتائج البحث يرمي استثناءً وينهار التطبيق. */
    @Test fun `search results never repeat a code`() {
        loadReal()
        for (sys in listOf(null, 'P', 'B', 'C', 'U')) {
            val codes = DtcDb.search("", sys).map { it.first }
            assertEquals("duplicate codes for system=$sys", codes.size, codes.toSet().size)
        }
    }
}
