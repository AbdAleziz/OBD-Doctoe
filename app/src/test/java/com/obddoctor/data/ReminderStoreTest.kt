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

/** اختبارات مخزن التذكيرات وقراءات العدّاد. */
class ReminderStoreTest {

    private lateinit var dir: File
    private val vin = "4T1BF1FK5JU000000"

    @Before fun setUp() {
        dir = Files.createTempDirectory("obddoctor-reminders").toFile()
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun store() = ReminderStore(File(dir, "reminders.json"))

    private fun reminder(id: String, status: ReminderStatus = ReminderStatus.OPEN) = Reminder(
        id = id,
        vin = vin,
        kind = ReminderKind.FOLLOW_UP,
        note = "متابعة",
        dueEpochDay = 100L,
        category = MaintenanceCategory.OTHER,
        customLabel = "",
        baseKm = null,
        baseEpochDay = 10L,
        intervalKm = null,
        intervalMonths = null,
        status = status,
        snoozedUntilEpochDay = null,
        createdAt = 1000L,
        doneAt = null,
    )

    @Test fun a_reminder_survives_a_reload() {
        val s = store()
        s.saveReminder(reminder("rem_1"))
        val back = store().reminders()
        assertEquals(1, back.size)
        assertEquals("rem_1", back[0].id)
        assertEquals(ReminderKind.FOLLOW_UP, back[0].kind)
        assertEquals(100L, back[0].dueEpochDay)
        assertEquals(ReminderStatus.OPEN, back[0].status)
    }

    @Test fun saving_the_same_id_replaces_it_instead_of_duplicating() {
        val s = store()
        s.saveReminder(reminder("rem_1"))
        s.saveReminder(reminder("rem_1", ReminderStatus.DONE))
        val back = store().reminders()
        assertEquals(1, back.size)
        assertEquals(ReminderStatus.DONE, back[0].status)
    }

    @Test fun a_reminder_can_be_deleted() {
        val s = store()
        s.saveReminder(reminder("rem_1"))
        s.deleteReminder("rem_1")
        assertTrue(store().reminders().isEmpty())
    }

    @Test fun the_latest_reading_is_the_newest_in_time_not_the_biggest_number() {
        val s = store()
        s.saveReading(OdometerReading("odo_1", vin, 200000L, 1000L))
        s.saveReading(OdometerReading("odo_2", vin, 150000L, 2000L))
        val last = store().latestReading(vin)
        assertNotNull(last)
        assertEquals("odo_2", last!!.id)
        assertEquals(150000L, last.km)
        assertEquals(2000L, last.at)
    }

    @Test fun readings_of_other_cars_are_not_mixed_in() {
        val s = store()
        s.saveReading(OdometerReading("odo_1", vin, 1000L, 1000L))
        s.saveReading(OdometerReading("odo_2", "OTHER", 9999L, 2000L))
        assertEquals(1, store().readingsFor(vin).size)
        assertNull(store().latestReading("THIRD"))
    }

    @Test fun a_corrupt_element_does_not_lose_the_rest() {
        val text = JSONObject()
            .put("version", 1)
            .put(
                "items",
                JSONArray()
                    .put(JSONObject().put("id", "rem_1").put("vin", vin).put("kind", "follow_up").put("status", "open"))
                    .put("broken"),
            )
            .put(
                "odometer",
                JSONArray()
                    .put(JSONObject().put("id", "odo_1").put("vin", vin).put("km", 10L).put("at", 5L))
                    .put(JSONObject().put("id", "odo_2").put("km", "not a number").put("at", 6L)),
            )
            .toString()
        val back = ReminderStore(File(dir, "x.json")).decodeAll(text)
        assertEquals(1, back.reminders.size)
        assertEquals(1, back.odometer.size)
        assertEquals("odo_1", back.odometer[0].id)
    }

    @Test fun merging_keeps_what_is_already_on_the_device() {
        val current = ReminderData(
            reminders = listOf(reminder("rem_1")),
            odometer = listOf(OdometerReading("odo_1", vin, 100L, 1L)),
        )
        val incoming = ReminderData(
            reminders = listOf(reminder("rem_2")),
            odometer = listOf(OdometerReading("odo_2", vin, 200L, 2L)),
        )
        val (added, merged) = ReminderStore(File(dir, "y.json")).mergeList(current, incoming)
        assertEquals(2, added)
        assertEquals(2, merged.reminders.size)
        assertEquals(2, merged.odometer.size)
    }
}
