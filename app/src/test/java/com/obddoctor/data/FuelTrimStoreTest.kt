package com.obddoctor.data

import com.obddoctor.obd.BankTrim
import com.obddoctor.obd.FuelTrimVerdict
import com.obddoctor.obd.LoopState
import com.obddoctor.obd.TrimCauseId
import com.obddoctor.obd.TrimSample
import com.obddoctor.obd.TrimSeverity
import com.obddoctor.obd.TrimStep
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * اختبارات تخزين نتائج تحليل تعديل الوقود: الحفظ والقراءة، وترقية المخطط.
 */
class FuelTrimStoreTest {

    private lateinit var dir: File
    private lateinit var file: File
    private lateinit var store: FuelTrimStore

    @Before fun setUp() {
        dir = Files.createTempDirectory("obddoctor-fueltrim").toFile()
        file = File(dir, "fuel_trims.json")
        store = FuelTrimStore(file)
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun record(
        id: String = "ftr_1",
        vin: String = "VIN123",
        timestamp: Long = 1_700_000_000_000L,
        verdict: FuelTrimVerdict = FuelTrimVerdict.PROBLEM,
    ) = FuelTrimRecord(
        id = id,
        vin = vin,
        timestamp = timestamp,
        verdict = verdict,
        severity = TrimSeverity.PROBLEM,
        loopState = LoopState.CLOSED,
        blockReason = null,
        causes = listOf(TrimCauseId.VACUUM_LEAK, TrimCauseId.STORED_DTC),
        dtcCount = 2,
        dtcCodes = listOf("P0171", "P0172"),
        coolantC = 91.5f,
        banks = listOf(
            BankTrim(1, TrimStep.IDLE, 4f, 6f, 10f, 12, TrimSeverity.ATTENTION),
            BankTrim(1, TrimStep.CRUISE, 2f, 3f, 5f, 12, TrimSeverity.NORMAL),
            BankTrim(2, TrimStep.IDLE, 1f, 1f, 2f, 12, TrimSeverity.NORMAL),
        ),
        samples = listOf(
            TrimSample(0L, 800f, 91.5f, 4f, 6f, 1f, 1f, 2, 2),
            TrimSample(1000L, 810f, 91.7f, 5f, 5f, 1f, 1f, 2, 2),
        ),
    )

    @Test fun `a saved result is read back unchanged`() {
        store.save(record())
        val list = store.list()
        assertEquals(1, list.size)
        val r = list.first()
        assertEquals("ftr_1", r.id)
        assertEquals("VIN123", r.vin)
        assertEquals(FuelTrimVerdict.PROBLEM, r.verdict)
        assertEquals(TrimSeverity.PROBLEM, r.severity)
        assertEquals(LoopState.CLOSED, r.loopState)
        assertNull(r.blockReason)
        assertEquals(listOf(TrimCauseId.VACUUM_LEAK, TrimCauseId.STORED_DTC), r.causes)
        assertEquals(2, r.dtcCount)
        assertEquals(listOf("P0171", "P0172"), r.dtcCodes)
        assertEquals(91.5f, r.coolantC!!, 0.001f)
        assertEquals(3, r.banks.size)
        assertEquals(10f, r.banks[0].total!!, 0.001f)
        assertEquals(TrimStep.CRUISE, r.banks[1].step)
        assertEquals(2, r.samples.size)
        assertEquals(4f, r.samples[0].stft!!, 0.001f)
        assertEquals(1f, r.samples[0].stftBank2!!, 0.001f)
        assertEquals(2, r.samples[0].fuelStatus)
    }

    @Test fun `the file carries the schema version`() {
        store.save(record())
        val root = JSONObject(file.readText(Charsets.UTF_8))
        assertEquals(FuelTrimMigrator.SCHEMA_VERSION, root.getInt("version"))
        assertEquals(1, root.getJSONArray("items").length())
    }

    @Test fun `saving the same id replaces the old result`() {
        store.save(record())
        store.save(record(verdict = FuelTrimVerdict.NORMAL))
        val list = store.list()
        assertEquals(1, list.size)
        assertEquals(FuelTrimVerdict.NORMAL, list.first().verdict)
    }

    @Test fun `results are filtered by car and the newest comes first`() {
        store.save(record(id = "a", vin = "VIN1", timestamp = 1L))
        store.save(record(id = "b", vin = "VIN1", timestamp = 2L))
        store.save(record(id = "c", vin = "VIN2", timestamp = 3L))
        val forOne = store.forVehicle("VIN1")
        assertEquals(2, forOne.size)
        assertEquals("b", forOne.first().id)
        assertEquals("b", store.latest("VIN1")!!.id)
        assertEquals(1, store.forVehicle("VIN2").size)
    }

    @Test fun `a result is deleted by its id`() {
        store.save(record())
        store.delete("ftr_1")
        assertTrue(store.list().isEmpty())
    }

    @Test fun `an old file without a version is upgraded when read`() {
        // الشكل القديم: مصفوفة على مستوى الجذر (بلا حقل إصدار)
        val legacy = JSONArray()
        val o = JSONObject()
        o.put("id", "old_1")
        o.put("vin", "VINOLD")
        o.put("ts", 123L)
        o.put("verdict", "attention")
        o.put("severity", "attention")
        o.put("loop", "closed")
        o.put("block", "")
        o.put("causes", JSONArray().put("weak_fuel"))
        o.put("dtcCount", 0)
        o.put("dtcCodes", JSONArray())
        o.put("coolant", 88.0)
        o.put("banks", JSONArray())
        o.put("samples", JSONArray())
        legacy.put(o)
        file.writeText(legacy.toString(), Charsets.UTF_8)

        val list = store.list()
        assertEquals(1, list.size)
        assertEquals("old_1", list.first().id)
        assertEquals(FuelTrimVerdict.ATTENTION, list.first().verdict)
        assertEquals(listOf(TrimCauseId.WEAK_FUEL), list.first().causes)
        assertEquals(88f, list.first().coolantC!!, 0.001f)
    }

    @Test fun `the migrator wraps the old shape into the current one`() {
        val legacy = JSONObject()
        legacy.put("version", 0)
        legacy.put("items", JSONArray().put(JSONObject().put("id", "x")))
        val migrated = FuelTrimMigrator.migrate(legacy)
        assertEquals(FuelTrimMigrator.SCHEMA_VERSION, migrated.getInt("version"))
        assertEquals(1, migrated.getJSONArray("items").length())
    }

    @Test fun `a broken file is read as empty instead of crashing`() {
        file.writeText("{not json", Charsets.UTF_8)
        assertTrue(store.list().isEmpty())
    }

    @Test fun `encoding and decoding keep the values`() {
        val list = listOf(record())
        val text = store.encodeAll(list)
        val back = store.decodeAll(text)
        assertEquals(1, back.size)
        assertEquals("ftr_1", back.first().id)
        assertEquals(10f, back.first().banks.first().total!!, 0.001f)
        assertEquals(2, back.first().samples.size)
    }

    @Test fun `merging adds only the new results`() {
        store.save(record(id = "a"))
        val added = store.merge(listOf(record(id = "a"), record(id = "b")))
        assertEquals(1, added)
        assertEquals(2, store.list().size)
    }

    @Test fun `replacing all keeps only the given results`() {
        store.save(record(id = "a"))
        store.replaceAll(listOf(record(id = "b")))
        val list = store.list()
        assertEquals(1, list.size)
        assertEquals("b", list.first().id)
    }

    @Test fun `the written file is valid json after every save`() {
        store.save(record())
        store.save(record(id = "b"))
        val root = JSONObject(file.readText(Charsets.UTF_8))
        assertNotNull(root.optJSONArray("items"))
        assertEquals(2, root.getJSONArray("items").length())
    }

    @Test fun a_negative_schema_version_does_not_hang_and_is_treated_as_old() {
        file.writeText("{\"version\":-3,\"items\":[]}", Charsets.UTF_8)
        // لو دارت الحلقة بلا نهاية لعلّق هذا الاختبار
        assertEquals(0, store.list().size)
        val migrated = FuelTrimMigrator.migrate(JSONObject().put("version", -1).put("items", JSONArray()))
        assertEquals(FuelTrimMigrator.SCHEMA_VERSION, migrated.getInt("version"))
    }

    @Test fun a_future_schema_version_is_left_untouched() {
        val future = JSONObject().put("version", 99).put("items", JSONArray())
        assertEquals(99, FuelTrimMigrator.migrate(future).getInt("version"))
    }

    @Test fun the_stage_of_the_measurement_is_saved_and_read_back() {
        store.save(record().copy(phase = MeasurePhase.BEFORE))
        assertEquals(MeasurePhase.BEFORE, store.list().first().phase)
    }

    @Test fun an_old_file_without_a_stage_is_read_as_unclassified() {
        // ملف إصدار 1: عناصر بلا حقل «phase»
        val item = JSONObject()
            .put("id", "old_1")
            .put("vin", "VINOLD")
            .put("ts", 123L)
            .put("verdict", "attention")
            .put("severity", "attention")
            .put("loop", "closed")
            .put("block", "")
            .put("causes", JSONArray())
            .put("dtcCount", 0)
            .put("dtcCodes", JSONArray())
            .put("coolant", 88.0)
            .put("banks", JSONArray())
            .put("samples", JSONArray())
        val root = JSONObject().put("version", 1).put("items", JSONArray().put(item))
        file.writeText(root.toString(), Charsets.UTF_8)

        val list = store.list()
        assertEquals(1, list.size)
        assertEquals(MeasurePhase.UNSET, list.first().phase)
    }

    @Test fun the_migrator_adds_the_stage_to_the_old_items() {
        val root = JSONObject().put("version", 1).put("items", JSONArray().put(JSONObject().put("id", "x")))
        val migrated = FuelTrimMigrator.migrate(root)
        assertEquals(FuelTrimMigrator.SCHEMA_VERSION, migrated.getInt("version"))
        assertEquals("", migrated.getJSONArray("items").getJSONObject(0).getString("phase"))
    }
}
