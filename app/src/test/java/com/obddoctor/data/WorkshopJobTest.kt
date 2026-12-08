package com.obddoctor.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** اختبارات الزبائن وأوامر العمل وبيانات الورشة (JVM خالص). */
class WorkshopJobTest {

    private lateinit var dir: File
    private val vin = "4T1BF1FK5JU000000"

    @Before fun setUp() {
        dir = Files.createTempDirectory("obddoctor-job").toFile()
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun store() = VehicleStore(File(dir, "vehicles.json"))

    private fun seeded(): VehicleStore = store().also {
        it.upsert(VehicleProfile(vin = vin, title = "Toyota Camry 2018", firstSeen = 1L, lastSeen = 2L))
    }

    // ------------------------------------------------------------ أمر العمل

    @Test fun job_fields_survive_a_reload_from_disk() {
        val s = seeded()
        s.updateJob(vin, "أبو علي", "07701234567", JobStatus.INSPECTING, "صوت من المحرك", "تبديل سير", now = 99L)
        val back = store().find(vin)!!
        assertEquals("أبو علي", back.customerName)
        assertEquals("07701234567", back.customerPhone)
        assertEquals(JobStatus.INSPECTING, back.jobStatus)
        assertEquals("صوت من المحرك", back.techNotes)
        assertEquals("تبديل سير", back.workDone)
        assertEquals(99L, back.jobUpdatedAt)
        assertTrue(back.hasJob)
    }

    @Test fun reading_the_car_again_does_not_wipe_customer_data() {
        // registerVehicle يبني VehicleProfile جديداً بلا بيانات الزبون عند كل اتصال بالسيارة
        val s = seeded()
        s.updateJob(vin, "سعد", "0780", JobStatus.RECEIVED, "n", "w", now = 5L)
        s.upsert(VehicleProfile(vin = vin, title = "Toyota Camry 2018", lastSeen = 1000L))
        val back = s.find(vin)!!
        assertEquals("سعد", back.customerName)
        assertEquals(JobStatus.RECEIVED, back.jobStatus)
        assertEquals("n", back.techNotes)
        assertEquals("w", back.workDone)
        assertEquals(5L, back.jobUpdatedAt)
        assertEquals(1000L, back.lastSeen)
    }

    @Test fun update_job_on_unknown_vehicle_returns_null_and_writes_nothing() {
        val s = store()
        assertNull(s.updateJob(vin, "x", "1", JobStatus.RECEIVED, "", "", now = 1L))
        assertTrue(s.list().isEmpty())
    }

    @Test fun update_job_cleans_and_caps_text() {
        val s = seeded()
        val long = "ا".repeat(Fields.MAX_NOTES + 500)
        s.updateJob(vin, "  علي\u0000\n  ", "٠٧٧٠-123 456", JobStatus.NONE, long, "a\r\nb", now = 1L)
        val v = s.find(vin)!!
        assertEquals("علي", v.customerName)
        assertEquals("0770123456", v.customerPhone)
        assertEquals(Fields.MAX_NOTES, v.techNotes.length)
        assertEquals("a\nb", v.workDone)
    }

    @Test fun legacy_vehicle_file_without_job_fields_still_loads() {
        File(dir, "vehicles.json").writeText(
            """[{"vin":"$vin","title":"Old","nickname":"","firstSeen":1,"lastSeen":2}]""",
        )
        val v = store().find(vin)!!
        assertEquals("", v.customerName)
        assertEquals(JobStatus.NONE, v.jobStatus)
        assertFalse(v.hasJob)
    }

    @Test fun unknown_job_status_key_falls_back_to_none() {
        File(dir, "vehicles.json").writeText("""[{"vin":"$vin","job":"something-new"}]""")
        assertEquals(JobStatus.NONE, store().find(vin)!!.jobStatus)
    }

    @Test fun status_flow_goes_received_inspecting_repaired_then_stops() {
        assertEquals(JobStatus.RECEIVED, JobStatus.NONE.next())
        assertEquals(JobStatus.INSPECTING, JobStatus.RECEIVED.next())
        assertEquals(JobStatus.REPAIRED, JobStatus.INSPECTING.next())
        assertNull(JobStatus.REPAIRED.next())
        JobStatus.entries.forEach { assertEquals(it, JobStatus.of(it.key)) }
    }

    // ----------------------------------------------------------- سيارة يدوية

    @Test fun manual_vehicle_gets_a_non_vin_id_and_is_listed() {
        val s = store()
        val p = s.addManual("  تويوتا كورولا 2005 ", now = 10L)
        assertNotNull(p)
        assertTrue(VehicleStore.isManual(p!!.vin))
        assertFalse(VehicleStore.isTrackable(p.vin))
        assertEquals("تويوتا كورولا 2005", p.display)
        assertEquals(1, s.list().size)
        // تحديث أمر العمل يعمل عليها كأي سيارة
        assertNotNull(s.updateJob(p.vin, "حسن", "0750", JobStatus.RECEIVED, "", "", now = 11L))
        assertEquals("حسن", s.find(p.vin)!!.customerName)
    }

    @Test fun two_manual_vehicles_never_share_an_id() {
        val s = store()
        val a = s.addManual("A", 1L)!!
        val b = s.addManual("A", 1L)!!
        assertTrue(a.vin != b.vin)
        assertEquals(2, s.list().size)
    }

    @Test fun manual_vehicle_with_blank_name_is_rejected() {
        val s = store()
        assertNull(s.addManual("   \n ", 1L))
        assertTrue(s.list().isEmpty())
    }

    // ------------------------------------------------------- البحث والتصفية

    private fun car(name: String, customer: String = "", phone: String = "", st: JobStatus = JobStatus.NONE) =
        VehicleProfile(vin = "VIN" + name.hashCode(), title = name, customerName = customer, customerPhone = phone, jobStatus = st)

    @Test fun search_matches_name_customer_and_arabic_variants() {
        val c = car("Toyota Camry", customer = "أحمد")
        assertTrue(c.matches("camry", FILTER_ALL))
        assertTrue(c.matches("احمد", FILTER_ALL)) // أ ← ا
        assertFalse(c.matches("honda", FILTER_ALL))
        assertTrue(c.matches("   ", FILTER_ALL))
    }

    @Test fun search_finds_phone_by_digits_even_with_country_code() {
        val c = car("X", phone = "+9647701234567")
        assertTrue(c.matches("770", FILTER_ALL))
        assertTrue(c.matches("7701234", FILTER_ALL))
        assertFalse(c.matches("99", FILTER_ALL)) // أقل من 3 أرقام لا يُعامل كهاتف
    }

    @Test fun status_filter_keeps_only_that_stage() {
        val a = car("A", st = JobStatus.RECEIVED)
        val b = car("B", st = JobStatus.REPAIRED)
        assertTrue(a.matches("", JobStatus.RECEIVED.key))
        assertFalse(b.matches("", JobStatus.RECEIVED.key))
        assertTrue(b.matches("", FILTER_ALL))
    }

    // ---------------------------------------------------------------- النصوص

    @Test fun phone_cleaner_keeps_digits_and_a_leading_plus_only() {
        assertEquals("+9647701234567", Fields.phone("+964 (770) 123-4567"))
        assertEquals("07701234567", Fields.phone("٠٧٧٠١٢٣٤٥٦٧"))
        assertEquals("123", Fields.phone("1+2+3")) // + في غير البداية يُحذف
        assertEquals(Fields.MAX_PHONE, Fields.phone("1".repeat(50)).length)
        assertEquals("", Fields.phone(null))
    }

    @Test fun line_cleaner_drops_control_characters_and_trims() {
        assertEquals("ab", Fields.line("  a\u0007\nb  ", 10))
        assertEquals("abc", Fields.line("abcdef", 3))
    }

    // ----------------------------------------------------------------- الورشة

    @Test fun workshop_round_trips_and_cleans_text() {
        val ws = WorkshopStore(File(dir, "workshop.json"))
        val saved = ws.save(WorkshopProfile(name = "  ورشة النور\n", phone = "0770 111 2222", address = "بغداد", logoStamp = 7L))
        assertEquals("ورشة النور", saved.name)
        val back = ws.load()
        assertEquals("ورشة النور", back.name)
        assertEquals("0770 111 2222", back.phone)
        assertEquals("بغداد", back.address)
        assertEquals(7L, back.logoStamp)
        assertTrue(back.hasText)
    }

    @Test fun workshop_defaults_when_file_missing_or_corrupt() {
        val f = File(dir, "workshop.json")
        assertFalse(WorkshopStore(f).load().hasText)
        f.writeText("{ not json")
        val p = WorkshopStore(f).load()
        assertFalse(p.hasText)
        assertEquals(0L, p.logoStamp)
    }

    @Test fun workshop_text_is_capped() {
        val ws = WorkshopStore(File(dir, "workshop.json"))
        val saved = ws.save(WorkshopProfile(name = "ن".repeat(500), address = "ع".repeat(500)))
        assertEquals(Fields.MAX_NAME, saved.name.length)
        assertEquals(Fields.MAX_ADDRESS, saved.address.length)
    }
}
