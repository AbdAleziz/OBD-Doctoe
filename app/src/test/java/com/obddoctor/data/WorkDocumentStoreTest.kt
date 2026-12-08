package com.obddoctor.data

import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** اختبارات مخزن عروض الأسعار والفواتير. */
class WorkDocumentStoreTest {

    private lateinit var dir: File
    private val vin = "4T1BF1FK5JU000000"

    @Before fun setUp() {
        dir = Files.createTempDirectory("obddoctor-docs").toFile()
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun store() = WorkDocumentStore(File(dir, "documents.json"))

    private fun doc(id: String, status: WorkDocStatus = WorkDocStatus.DRAFT) = WorkDocument(
        id = id,
        type = WorkDocType.QUOTE,
        status = status,
        number = if (status == WorkDocStatus.DRAFT) null else "Q-2026-0001",
        vin = vin,
        issuedAt = if (status == WorkDocStatus.DRAFT) null else 1000L,
        customerName = "أبو أحمد",
        customerPhone = "07701234567",
        plate = "12345",
        vehicleTitle = "Toyota Camry",
        mileageKm = 120000L,
        currency = Currency.IQD,
        items = listOf(
            WorkItem(
                id = "itm_1",
                title = "تبديل بواجيات",
                codes = listOf("P0420"),
                lines = listOf(
                    WorkLine("lin_1", LineKind.PART, "بواجيات", 2, 25000L),
                    WorkLine("lin_2", LineKind.LABOR, "أجرة", 1, 10000L),
                ),
            ),
        ),
        discount = 0L,
        notes = "",
        validDays = null,
        sourceQuoteId = null,
        paidAt = null,
        voidedAt = null,
        voidReason = "",
    )

    @Test fun a_document_survives_a_reload_with_its_items_and_codes() {
        store().save(doc("qt_1"))
        val back = store().find("qt_1")
        assertEquals(WorkDocType.QUOTE, back?.type)
        assertEquals(WorkDocStatus.DRAFT, back?.status)
        assertNull(back?.number)
        assertEquals("أبو أحمد", back?.customerName)
        assertEquals(Currency.IQD, back?.currency)
        assertEquals(1, back?.items?.size)
        assertEquals("تبديل بواجيات", back?.items?.get(0)?.title)
        assertEquals(listOf("P0420"), back?.items?.get(0)?.codes)
        assertEquals(2, back?.items?.get(0)?.lines?.size)
        assertEquals(25000L, back?.items?.get(0)?.lines?.get(0)?.unitPrice)
    }

    @Test fun a_draft_can_be_deleted_but_the_store_does_not_decide_that() {
        store().save(doc("qt_1"))
        store().delete("qt_1")
        assertTrue(store().list().isEmpty())
    }

    @Test fun a_corrupt_document_does_not_lose_the_rest() {
        val text = JSONObject()
            .put("version", 1)
            .put(
                "items",
                JSONArray()
                    .put(JSONObject().put("id", "qt_1").put("type", "quote").put("status", "issued").put("number", "Q-2026-0001"))
                    .put("broken")
                    .put(JSONObject().put("id", "qt_2").put("type", "invoice").put("status", "paid")),
            )
            .toString()
        val back = WorkDocumentStore(File(dir, "x.json")).decodeAll(text)
        assertEquals(2, back.size)
        assertEquals("qt_1", back[0].id)
        assertEquals("qt_2", back[1].id)
    }

    @Test fun merging_adds_only_new_ids() {
        val current = listOf(doc("qt_1"))
        val incoming = listOf(doc("qt_1"), doc("qt_2"))
        val (added, merged) = WorkDocumentStore(File(dir, "y.json")).mergeList(current, incoming)
        assertEquals(1, added)
        assertEquals(2, merged.size)
    }
}
