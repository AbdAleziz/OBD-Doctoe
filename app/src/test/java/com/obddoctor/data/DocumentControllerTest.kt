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
import java.time.Instant
import java.time.ZoneId

/** اختبارات عمليات المستندات (إصدار، حالة، إلغاء، تحويل) على مخزن حقيقي. */
class DocumentControllerTest {

    private lateinit var dir: File
    private val vin = "4T1BF1FK5JU000000"
    private val zone = ZoneId.of("Asia/Baghdad")

    @Before fun setUp() {
        dir = Files.createTempDirectory("obddoctor-docctrl").toFile()
    }

    @After fun tearDown() {
        dir.deleteRecursively()
    }

    private fun store() = WorkDocumentStore(File(dir, "documents.json"))

    private fun controller() = DocumentController(store())

    private fun draft(items: List<WorkItem> = listOf(
        WorkItem(
            "itm_1",
            "تبديل بواجيات",
            listOf("P0420"),
            listOf(WorkLine("lin_1", LineKind.PART, "بواجيات", 2, 25000L)),
        ),
    )) = WorkDocument(
        id = "qt_1",
        type = WorkDocType.QUOTE,
        status = WorkDocStatus.DRAFT,
        number = null,
        vin = vin,
        issuedAt = null,
        customerName = "أبو أحمد",
        customerPhone = "07701234567",
        plate = "12345",
        vehicleTitle = "Toyota Camry",
        mileageKm = 120000L,
        currency = Currency.IQD,
        items = items,
        discount = 0L,
        notes = "",
        validDays = null,
        sourceQuoteId = null,
        paidAt = null,
        voidedAt = null,
        voidReason = "",
    )

    @Test fun issuing_numbers_the_document_and_freezes_the_snapshot() {
        val c = controller()
        val issued = c.issue(draft(), 1000L, zone)
        assertNotNull(issued)
        assertEquals(WorkDocStatus.ISSUED, issued!!.status)
        assertNotNull(issued.number)
        assertTrue(issued.number!!.startsWith("Q-"))
        assertEquals(1000L, issued.issuedAt)
        assertEquals("أبو أحمد", issued.customerName)
    }

    @Test fun editing_the_customer_file_does_not_change_an_issued_document() {
        val vehicles = VehicleStore(File(dir, "vehicles.json"))
        vehicles.upsert(VehicleProfile(vin = vin, title = "Toyota Camry", customerName = "أبو أحمد"))
        val c = DocumentController(store(), vehicles)
        val issued = c.issue(draft(), 1000L, zone)!!

        // الزبون غيّر اسمه في ملفه
        vehicles.updateJob(vin, "أبو علي", "07700000000", "999", 130000L, JobStatus.RECEIVED, "", "", 2000L)

        val back = store().find(issued.id)!!
        assertEquals("أبو أحمد", back.customerName)
        assertEquals(120000L, back.mileageKm)
    }

    @Test fun an_invalid_document_cannot_be_issued() {
        val c = controller()
        assertNull(c.issue(draft(items = emptyList()), 1000L, zone))
        assertTrue(store().list().isEmpty())
    }

    @Test fun an_issued_document_cannot_be_edited_or_deleted() {
        val c = controller()
        val issued = c.issue(draft(), 1000L, zone)!!
        assertNull(c.saveDraft(issued.copy(items = emptyList())))
        assertFalse(c.delete(issued))
        assertEquals(1, store().list().size)
    }

    @Test fun a_quote_can_be_accepted_then_converted_to_an_invoice() {
        val c = controller()
        val issued = c.issue(draft(), 1000L, zone)!!
        val accepted = c.changeStatus(issued, WorkDocStatus.ACCEPTED, 2000L)
        assertNotNull(accepted)
        assertEquals(WorkDocStatus.ACCEPTED, accepted!!.status)

        val invoice = c.convertToInvoice(accepted, 3000L)
        assertNotNull(invoice)
        assertEquals(WorkDocType.INVOICE, invoice!!.type)
        assertEquals(WorkDocStatus.DRAFT, invoice.status)
        assertNull(invoice.number)
        assertEquals(issued.id, invoice.sourceQuoteId)
        assertEquals(issued.items.size, invoice.items.size)
        // العرض الأصلي لم يتغيّر
        assertEquals(WorkDocStatus.ACCEPTED, store().find(issued.id)!!.status)
    }

    @Test fun a_quote_cannot_be_converted_before_it_is_accepted() {
        val c = controller()
        val issued = c.issue(draft(), 1000L, zone)!!
        assertNull(c.convertToInvoice(issued, 3000L))
    }

    @Test fun voiding_needs_a_reason_and_keeps_the_document() {
        val c = controller()
        val issued = c.issue(draft(), 1000L, zone)!!
        assertNull(c.void(issued, "   ", 2000L))
        val voided = c.void(issued, "طلب الزبون", 2000L)
        assertNotNull(voided)
        assertEquals(WorkDocStatus.VOID, voided!!.status)
        assertEquals("طلب الزبون", voided.voidReason)
        assertEquals(1, store().list().size)
    }

    @Test fun a_draft_can_be_deleted() {
        val c = controller()
        c.saveDraft(draft())
        assertTrue(c.delete(draft()))
        assertTrue(store().list().isEmpty())
    }

    @Test fun an_invoice_can_be_marked_as_paid() {
        val c = controller()
        val invoice = draft().copy(
            id = "qt_2",
            type = WorkDocType.INVOICE,
            status = WorkDocStatus.ISSUED,
            number = "INV-2026-0001",
            issuedAt = 1000L,
        )
        val paid = c.changeStatus(invoice, WorkDocStatus.PAID, 5000L)
        assertNotNull(paid)
        assertEquals(WorkDocStatus.PAID, paid!!.status)
        assertEquals(5000L, paid.paidAt)
    }

    @Test fun the_number_follows_the_documents_already_in_the_store() {
        val c = controller()
        // سنة الإصدار من لحظة الإصدار نفسها (لا من ساعة النظام)
        val now = System.currentTimeMillis()
        c.issue(draft(), now, zone)
        val second = c.issue(draft().copy(id = "qt_2"), now + 1000L, zone)
        assertNotNull(second)
        val year = Instant.ofEpochMilli(now).atZone(zone).year
        assertEquals("Q-$year-0002", second!!.number)
    }
}
