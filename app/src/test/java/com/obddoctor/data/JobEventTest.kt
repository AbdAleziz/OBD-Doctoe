package com.obddoctor.data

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

/** اختبارات سجل أحداث الشغل (تسجيل عند تغيّر المرحلة فقط) وتخزينه. */
class JobEventTest {

    private lateinit var dir: File
    private val vin = "4T1BF1FK5JU000000"

    @Before fun setUp() {
        dir = Files.createTempDirectory("obddoctor-events").toFile()
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun store() = JobEventStore(File(dir, "job_events.json"))

    // -------------------------------------------------------------- المسجّل

    @Test fun a_first_stage_change_is_recorded() {
        val e = JobEventRecorder.recordIfChanged(null, JobStatus.RECEIVED, 1000L, vin)
        assertNotNull(e)
        assertEquals(JobStatus.RECEIVED, e!!.status)
        assertEquals(vin, e.vin)
        assertEquals(1000L, e.at)
        assertTrue(e.id.startsWith("jev_"))
    }

    @Test fun the_same_stage_again_records_nothing() {
        assertNull(JobEventRecorder.recordIfChanged(JobStatus.RECEIVED, JobStatus.RECEIVED, 1000L, vin))
        assertNull(JobEventRecorder.recordIfChanged(JobStatus.INSPECTING, JobStatus.INSPECTING, 2000L, vin))
    }

    @Test fun a_stage_change_is_recorded_once_per_change() {
        assertNotNull(JobEventRecorder.recordIfChanged(JobStatus.RECEIVED, JobStatus.INSPECTING, 1000L, vin))
        assertNull(JobEventRecorder.recordIfChanged(JobStatus.INSPECTING, JobStatus.INSPECTING, 2000L, vin))
        assertNotNull(JobEventRecorder.recordIfChanged(JobStatus.INSPECTING, JobStatus.REPAIRED, 3000L, vin))
    }

    @Test fun going_back_to_no_job_records_nothing() {
        assertNull(JobEventRecorder.recordIfChanged(JobStatus.RECEIVED, JobStatus.NONE, 1000L, vin))
    }

    @Test fun event_ids_have_the_project_format() {
        val e = JobEventRecorder.recordIfChanged(null, JobStatus.RECEIVED, 123456L, vin)!!
        assertTrue(e.id.startsWith("jev_123456_"))
    }

    // -------------------------------------------------------------- المخزن

    @Test fun events_survive_a_reload_and_keep_their_order() {
        val s = store()
        s.append(JobEvent("jev_1", vin, JobStatus.RECEIVED, 1000L))
        s.append(JobEvent("jev_2", vin, JobStatus.INSPECTING, 2000L))
        s.append(JobEvent("jev_3", vin, JobStatus.REPAIRED, 3000L))
        val back = store().list()
        assertEquals(3, back.size)
        assertEquals(JobStatus.RECEIVED, back[0].status)
        assertEquals(JobStatus.REPAIRED, back[2].status)
        assertEquals(3, store().forVehicle(vin).size)
        assertEquals(0, store().forVehicle("OTHER").size)
    }

    @Test fun a_corrupt_element_does_not_lose_the_rest() {
        val text = JSONObject()
            .put("version", 1)
            .put(
                "items",
                JSONArray()
                    .put(JSONObject().put("id", "jev_1").put("vin", vin).put("status", "received").put("at", 1000L))
                    .put("not an object")
                    .put(JSONObject().put("id", "jev_2").put("vin", vin).put("status", "repaired").put("at", 2000L)),
            )
            .toString()
        val back = JobEventStore(File(dir, "x.json")).decodeAll(text)
        assertEquals(2, back.size)
        assertEquals("jev_1", back[0].id)
        assertEquals("jev_2", back[1].id)
    }

    @Test fun the_legacy_array_shape_is_upgraded() {
        val text = JSONArray()
            .put(JSONObject().put("id", "jev_1").put("vin", vin).put("status", "received").put("at", 1000L))
            .toString()
        val back = JobEventStore(File(dir, "y.json")).decodeAll(text)
        assertEquals(1, back.size)
        assertEquals(JobStatus.RECEIVED, back[0].status)
    }

    @Test fun merging_adds_only_new_ids() {
        val current = listOf(JobEvent("jev_1", vin, JobStatus.RECEIVED, 1000L))
        val incoming = listOf(
            JobEvent("jev_1", vin, JobStatus.RECEIVED, 1000L),
            JobEvent("jev_2", vin, JobStatus.REPAIRED, 2000L),
        )
        val (added, merged) = JobEventStore(File(dir, "z.json")).mergeList(current, incoming)
        assertEquals(1, added)
        assertEquals(2, merged.size)
    }
}
