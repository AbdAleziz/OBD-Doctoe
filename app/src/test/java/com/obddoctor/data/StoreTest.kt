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

/** اختبارات تخزين الجلسات وسجل الأعطال وملفات السيارات (JVM خالص، بلا أندرويد). */
class StoreTest {

    private lateinit var dir: File

    @Before fun setUp() {
        dir = Files.createTempDirectory("obddoctor-test").toFile()
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    // -------------------------------------------------------------- التسجيل

    @Test fun recorder_writes_a_csv_that_can_be_read_back() {
        val store = SessionStore(dir)
        val recorder = SessionRecorder(store)
        val pids = listOf(com.obddoctor.obd.Pid.RPM, com.obddoctor.obd.Pid.SPEED)
        val session = recorder.start("4T1BF1FK5JU000000", "Toyota Camry 2018", pids)
        assertNotNull(session)
        assertTrue(recorder.isActive)

        val t0 = session!!.startedAt
        recorder.record(mapOf(com.obddoctor.obd.Pid.RPM to 850f, com.obddoctor.obd.Pid.SPEED to 42f), t0)
        recorder.record(mapOf(com.obddoctor.obd.Pid.RPM to 900f, com.obddoctor.obd.Pid.SPEED to 45f), t0 + 1000L)

        val saved = recorder.stop(t0 + 2000L)
        assertNotNull(saved)
        assertEquals(2, saved!!.sampleCount)
        assertEquals(2, saved.pids.size)

        val csv = store.csvFile(saved.id)
        assertTrue(csv.exists())
        val lines = csv.readLines().filter { it.isNotBlank() }
        assertEquals(3, lines.size)
        assertTrue(lines[0].startsWith("elapsed_s,clock"))
        assertTrue(lines[0].contains("RPM"))
        assertTrue(lines[1].contains("850"))

        val samples = LogCsv.parse(csv.readText(), pids)
        assertEquals(2, samples.size)
        assertEquals(850f, samples[0].values["RPM"]!!, 0.001f)
        assertEquals(45f, samples[1].values["SPEED"]!!, 0.001f)
        assertEquals(1000L, samples[1].elapsedMs)
    }

    @Test fun recorder_respects_the_sampling_interval() {
        val store = SessionStore(dir)
        val recorder = SessionRecorder(store)
        recorder.intervalMs = 1000L
        val session = recorder.start("", "demo", listOf(com.obddoctor.obd.Pid.RPM))!!
        val t0 = session.startedAt
        // العيّنة الأولى تُكتب دائماً، ثم تُتجاهل ما يأتي قبل مرور الفاصل الزمني
        assertTrue(recorder.record(mapOf(com.obddoctor.obd.Pid.RPM to 800f), t0))
        assertFalse(recorder.record(mapOf(com.obddoctor.obd.Pid.RPM to 805f), t0 + 500L))
        assertTrue(recorder.record(mapOf(com.obddoctor.obd.Pid.RPM to 810f), t0 + 1000L))
        assertFalse(recorder.record(mapOf(com.obddoctor.obd.Pid.RPM to 820f), t0 + 1500L))
        val saved = recorder.stop(t0 + 2000L)
        assertEquals(2, saved!!.sampleCount)
    }

    @Test fun session_store_lists_newest_first_and_deletes_both_files() {
        val store = SessionStore(dir)
        store.save(LogSession("a", "VIN1", "Car A", 1000L, 2000L, listOf("RPM"), 3))
        store.save(LogSession("b", "VIN2", "Car B", 5000L, 6000L, listOf("RPM"), 7))
        val list = store.list()
        assertEquals(2, list.size)
        assertEquals("b", list[0].id)
        assertEquals(7, list[0].sampleCount)
        store.delete("b")
        assertEquals(1, store.list().size)
        assertNull(store.load("b"))
    }

    private fun sessionJson(id: String) =
        org.json.JSONObject().put("id", id).put("vin", "V").put("title", "T").toString()

    @Test fun session_decode_accepts_generated_and_simple_ids() {
        val store = SessionStore(dir)
        assertEquals("log_1767225600000_ab12cd", store.decode(sessionJson("log_1767225600000_ab12cd")).id)
        assertEquals("a-B_9", store.decode(sessionJson("a-B_9")).id)
        assertEquals("x".repeat(100), store.decode(sessionJson("x".repeat(100))).id)
    }

    @Test fun session_decode_rejects_ids_that_could_escape_the_folder() {
        val store = SessionStore(dir)
        val bad = listOf(
            "", "../evil", "..", ".", "a/b", "a\\b", "/etc/passwd", "C:\\x", "a.b", "a b",
            "evil.json", "a\u0000b", "\u0627\u0628", "x".repeat(101), "a\n", "log_1/../../x",
        )
        for (id in bad) {
            val failed = runCatching { store.decode(sessionJson(id)) }.isFailure
            assertTrue("id should be rejected: [$id]", failed)
        }
    }

    @Test fun session_decode_rejects_a_missing_id() {
        val store = SessionStore(dir)
        assertTrue(runCatching { store.decode("{\"vin\":\"V\"}") }.isFailure)
    }

    @Test fun session_store_ignores_a_stray_file_with_a_bad_id_in_the_list() {
        val store = SessionStore(dir)
        store.save(LogSession("good", "V", "Car", 1000L, 2000L, listOf("RPM"), 1))
        File(store.dir(), "bad.json").writeText(sessionJson("../evil"), Charsets.UTF_8)
        assertEquals(listOf("good"), store.list().map { it.id })
    }

    @Test fun session_store_refuses_to_load_or_delete_a_bad_id() {
        val store = SessionStore(File(dir, "sessions"))
        val outside = File(dir, "victim.json")
        outside.writeText("keep", Charsets.UTF_8)
        assertNull(store.load("../victim"))
        store.delete("../victim")
        assertTrue(outside.exists())
        assertTrue(runCatching { store.csvFile("../victim") }.isFailure)
    }

    @Test fun session_store_csv_lookup_for_the_ui_never_throws() {
        val store = SessionStore(File(dir, "sessions"))
        assertNull(store.csvFileOrNull("../victim"))
        assertNull(store.csvFileOrNull(""))
        assertEquals("log_1_ab.csv", store.csvFileOrNull("log_1_ab")!!.name)
    }

    // -------------------------------------------------------------- الأعطال

    private fun snap(id: String, kind: SnapshotKind, codes: List<String>, at: Long) = FaultSnapshot(
        id = id,
        vin = "4T1BF1FK5JU000000",
        carTitle = "Toyota Camry",
        timestamp = at,
        kind = kind,
        mil = codes.isNotEmpty(),
        codes = codes.map { FaultCode(it) },
    )

    @Test fun fault_log_keeps_history_and_ignores_identical_duplicates() {
        val store = FaultLogStore(File(dir, "faults.json"))
        assertTrue(store.append(snap("1", SnapshotKind.SCAN, listOf("P0420"), 1000L)))
        assertFalse(store.append(snap("2", SnapshotKind.SCAN, listOf("P0420"), 2000L)))
        assertTrue(store.append(snap("3", SnapshotKind.BEFORE_CLEAR, listOf("P0420"), 3000L)))
        assertTrue(store.append(snap("4", SnapshotKind.SCAN, listOf("P0420", "P0171"), 4000L)))

        val list = store.list()
        assertEquals(3, list.size)
        assertEquals("4", list[0].id)
        assertEquals(SnapshotKind.SCAN, list[0].kind)
        assertEquals(2, list[0].codes.size)
    }

    @Test fun fault_log_deletion_works() {
        val store = FaultLogStore(File(dir, "faults.json"))
        store.append(snap("1", SnapshotKind.SCAN, listOf("P0420"), 1000L))
        store.append(snap("2", SnapshotKind.SCAN, listOf("P0171"), 2000L))
        store.delete("1")
        val list = store.list()
        assertEquals(1, list.size)
        assertEquals("2", list[0].id)
    }

    @Test fun diff_shows_kept_added_and_removed_codes() {
        val before = snap("b", SnapshotKind.BEFORE_CLEAR, listOf("P0420", "P0171"), 1000L)
        val after = snap("a", SnapshotKind.AFTER_CLEAR, listOf("P0420", "P0300"), 2000L)
        val d = diffSnapshots(before, after)
        assertEquals(listOf("P0420"), d.kept)
        assertEquals(listOf("P0300"), d.added)
        assertEquals(listOf("P0171"), d.removed)
        assertTrue(d.changed)
    }

    // ------------------------------------------------------------- السيارات

    @Test fun vehicle_store_creates_updates_and_deletes_profiles() {
        val store = VehicleStore(File(dir, "vehicles.json"))
        assertNull(store.find("4T1BF1FK5JU000000"))

        store.upsert(VehicleProfile(vin = "4T1BF1FK5JU000000", title = "Toyota Camry", firstSeen = 100L, lastSeen = 200L))
        assertEquals(1, store.list().size)

        store.upsert(VehicleProfile(vin = "4T1BF1FK5JU000000", title = "Toyota Camry", firstSeen = 999L, lastSeen = 300L, nickname = "سيارة أبو أحمد"))
        val p = store.find("4t1bf1fk5ju000000")
        assertNotNull(p)
        assertEquals("سيارة أبو أحمد", p!!.nickname)
        assertEquals(100L, p.firstSeen)
        assertEquals(300L, p.lastSeen)

        store.delete("4T1BF1FK5JU000000")
        assertEquals(0, store.list().size)
    }

    @Test fun vehicle_settings_survive_an_update() {
        val store = VehicleStore(File(dir, "vehicles.json"))
        store.upsert(VehicleProfile(vin = "4T1BF1FK5JU000000", title = "Toyota", dashLayout = "RPM:G", sensors = "RPM,SPEED"))
        store.upsert(VehicleProfile(vin = "4T1BF1FK5JU000000", title = "Toyota 2018", lastSeen = 500L))
        val p = store.find("4T1BF1FK5JU000000")!!
        assertEquals("RPM:G", p.dashLayout)
        assertEquals("RPM,SPEED", p.sensors)
    }

    @Test fun only_a_valid_vin_gets_a_profile() {
        assertTrue(VehicleStore.isTrackable("4T1BF1FK5JU000000"))
        assertFalse(VehicleStore.isTrackable(""))
        assertFalse(VehicleStore.isTrackable("12345"))
    }

    // ------------------------------------------------------------- البطارية

    @Test fun the_stage_of_a_battery_measurement_is_saved_and_read_back() {
        val store = BatteryStore(File(dir, "battery.json"))
        store.save(
            BatteryResult(
                id = "b1",
                vin = "VIN1",
                timestamp = 1000L,
                cranking = 9.4f,
                phase = MeasurePhase.BEFORE,
            ),
        )
        assertEquals(MeasurePhase.BEFORE, store.list().first().phase)
    }

    @Test fun an_old_battery_record_without_a_stage_is_read_as_unclassified() {
        val file = File(dir, "battery.json")
        file.writeText(
            "[{\"id\":\"b1\",\"vin\":\"VIN1\",\"timestamp\":1000,\"cranking\":9.4}]",
            Charsets.UTF_8,
        )
        val list = BatteryStore(file).list()
        assertEquals(1, list.size)
        assertEquals(MeasurePhase.UNSET, list.first().phase)
    }
}
