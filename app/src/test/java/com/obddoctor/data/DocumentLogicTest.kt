package com.obddoctor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** اختبارات منطق المستندات: المجاميع والترقيم والقواعد (JVM صرفة). */
class DocumentLogicTest {

    private fun line(id: String, qty: Int, price: Long) =
        WorkLine(id, LineKind.PART, "وصف", qty, price)

    private fun item(id: String, vararg lines: WorkLine) =
        WorkItem(id, "شغلة", emptyList(), lines.toList())

    private fun doc(
        type: WorkDocType = WorkDocType.QUOTE,
        status: WorkDocStatus = WorkDocStatus.DRAFT,
        currency: Currency = Currency.IQD,
        items: List<WorkItem> = listOf(item("itm_1", line("l1", 2, 25000L))),
        discount: Long = 0L,
        number: String? = null,
    ) = WorkDocument(
        id = "qt_1",
        type = type,
        status = status,
        number = number,
        vin = "VIN",
        issuedAt = null,
        customerName = "أبو أحمد",
        customerPhone = "07701234567",
        plate = "12345",
        vehicleTitle = "Toyota",
        mileageKm = 100000L,
        currency = currency,
        items = items,
        discount = discount,
        notes = "",
        validDays = null,
        sourceQuoteId = null,
        paidAt = null,
        voidedAt = null,
        voidReason = "",
    )

    // ------------------------------------------------------------ المجاميع

    @Test fun totals_are_computed_in_dinar_and_dollar() {
        val iqd = doc(items = listOf(item("i1", line("l1", 2, 25000L))))
        assertEquals(50000L, DocumentMath.subtotal(iqd))
        assertEquals(50000L, DocumentMath.total(iqd))

        val usd = doc(
            currency = Currency.USD,
            items = listOf(item("i1", line("l1", 3, 1250L))),
        )
        assertEquals(3750L, DocumentMath.subtotal(usd))
        assertEquals(3750L, DocumentMath.total(usd))
    }

    @Test fun the_discount_is_subtracted_from_the_subtotal() {
        val d = doc(items = listOf(item("i1", line("l1", 1, 100000L))), discount = 25000L)
        assertEquals(75000L, DocumentMath.total(d))
        assertTrue(DocumentMath.discountValid(d))
    }

    @Test fun a_discount_bigger_than_the_subtotal_is_refused() {
        val d = doc(items = listOf(item("i1", line("l1", 1, 1000L))), discount = 1001L)
        assertFalse(DocumentMath.discountValid(d))
        assertFalse(DocumentMath.isValid(d))
    }

    @Test fun a_negative_discount_is_refused() {
        val d = doc(discount = -1L)
        assertFalse(DocumentMath.discountValid(d))
    }

    @Test fun an_overflow_is_refused_instead_of_being_wrapped() {
        val big = doc(items = listOf(item("i1", line("l1", 999, 999_999_999_999L))))
        assertNull(DocumentMath.lineTotal(big.items[0].lines[0]))
        assertNull(DocumentMath.subtotal(big))
        assertNull(DocumentMath.total(big))
    }

    @Test fun an_invalid_document_is_not_valid() {
        assertFalse(DocumentMath.isValid(doc(items = emptyList())))
        assertFalse(DocumentMath.isValid(doc(items = listOf(item("i1", line("l1", 0, 100L))))))
        assertFalse(DocumentMath.isValid(doc(items = listOf(item("i1", line("l1", 1000, 100L))))))
        assertFalse(DocumentMath.isValid(doc(items = listOf(item("i1", line("l1", 1, -5L))))))
        assertTrue(DocumentMath.isValid(doc()))
    }

    // ------------------------------------------------------------- الترقيم

    @Test fun the_first_number_of_the_year_is_one() {
        assertEquals("Q-2026-0001", DocumentNumbering.nextNumber(emptyList(), WorkDocType.QUOTE, 2026))
        assertEquals("INV-2026-0001", DocumentNumbering.nextNumber(emptyList(), WorkDocType.INVOICE, 2026))
    }

    @Test fun the_next_number_follows_the_biggest_one_of_the_same_year_and_type() {
        val existing = listOf(
            doc(number = "Q-2026-0001"),
            doc(number = "Q-2026-0007"),
            doc(number = "INV-2026-0004"),
            doc(number = "Q-2025-0099"),
        )
        assertEquals("Q-2026-0008", DocumentNumbering.nextNumber(existing, WorkDocType.QUOTE, 2026))
        assertEquals("INV-2026-0005", DocumentNumbering.nextNumber(existing, WorkDocType.INVOICE, 2026))
    }

    @Test fun a_new_year_starts_from_one_again() {
        val existing = listOf(doc(number = "Q-2026-0012"))
        assertEquals("Q-2027-0001", DocumentNumbering.nextNumber(existing, WorkDocType.QUOTE, 2027))
    }

    @Test fun a_voided_document_keeps_its_number_so_it_is_not_reused() {
        val existing = listOf(doc(status = WorkDocStatus.VOID, number = "Q-2026-0003"))
        assertEquals("Q-2026-0004", DocumentNumbering.nextNumber(existing, WorkDocType.QUOTE, 2026))
    }

    @Test fun duplicate_numbers_after_a_merge_are_reported_and_never_renumbered() {
        val existing = listOf(doc(number = "Q-2026-0001"), doc(number = "Q-2026-0001"))
        assertEquals(setOf("Q-2026-0001"), DocumentNumbering.duplicateNumbers(existing))
        // الرقم التالي لا يعيد استعمال الرقم المكرر
        assertEquals("Q-2026-0002", DocumentNumbering.nextNumber(existing, WorkDocType.QUOTE, 2026))
    }

    // ------------------------------------------------------------- القواعد

    @Test fun an_issued_document_is_not_editable_or_deletable() {
        val issued = doc(status = WorkDocStatus.ISSUED, number = "Q-2026-0001")
        assertFalse(DocumentRules.canEdit(issued))
        assertFalse(DocumentRules.canDelete(issued))
        assertTrue(DocumentRules.canVoid(issued))
    }

    @Test fun a_draft_has_no_pdf_but_an_issued_one_has() {
        assertFalse(DocumentRules.pdfAllowed(doc(status = WorkDocStatus.DRAFT)))
        assertTrue(DocumentRules.pdfAllowed(doc(status = WorkDocStatus.ISSUED, number = "Q-2026-0001")))
        assertTrue(DocumentRules.pdfAllowed(doc(status = WorkDocStatus.PAID, number = "INV-2026-0001")))
        assertFalse(DocumentRules.pdfAllowed(doc(status = WorkDocStatus.VOID, number = "Q-2026-0001")))
    }

    @Test fun only_an_accepted_quote_can_become_an_invoice() {
        assertFalse(DocumentRules.canConvertToInvoice(doc(status = WorkDocStatus.DRAFT)))
        assertFalse(DocumentRules.canConvertToInvoice(doc(status = WorkDocStatus.ISSUED, number = "Q-2026-0001")))
        assertTrue(DocumentRules.canConvertToInvoice(doc(status = WorkDocStatus.ACCEPTED, number = "Q-2026-0001")))
        val invoice = doc(type = WorkDocType.INVOICE, status = WorkDocStatus.ISSUED, number = "INV-2026-0001")
        assertFalse(DocumentRules.canConvertToInvoice(invoice))
    }

    @Test fun only_an_issued_quote_can_be_accepted_or_rejected() {
        val issued = doc(status = WorkDocStatus.ISSUED, number = "Q-2026-0001")
        assertTrue(DocumentRules.canAccept(issued))
        assertTrue(DocumentRules.canReject(issued))
        assertFalse(DocumentRules.canMarkPaid(issued))
        val invoice = doc(type = WorkDocType.INVOICE, status = WorkDocStatus.ISSUED, number = "INV-2026-0001")
        assertTrue(DocumentRules.canMarkPaid(invoice))
        assertFalse(DocumentRules.canAccept(invoice))
    }

    // --------------------------------------------------------- صيغة الكود

    @Test fun a_code_must_be_a_system_letter_plus_four_hex_digits() {
        assertTrue(DtcCodes.isValid("P0420"))
        assertTrue(DtcCodes.isValid("p0420"))
        assertTrue(DtcCodes.isValid("b1234"))
        assertTrue(DtcCodes.isValid("U0100"))
        assertTrue(DtcCodes.isValid("C1234"))
        assertFalse(DtcCodes.isValid("X0420"))
        assertFalse(DtcCodes.isValid("P042"))
        assertFalse(DtcCodes.isValid("P04200"))
        assertFalse(DtcCodes.isValid("P04G0"))
        assertFalse(DtcCodes.isValid(""))
        assertEquals("P0420", DtcCodes.normalize(" p0420 "))
        assertNull(DtcCodes.normalize("P042"))
    }

    // ------------------------------------------------------ اسم الملف الآمن

    @Test fun the_file_name_holds_the_number_only() {
        assertEquals("Q-2026-0001", safeDocFileName("Q-2026-0001"))
        assertEquals("INV_2026_0001", safeDocFileName("INV/2026\u00000001"))
        assertEquals("document", safeDocFileName("  "))
        assertFalse(safeDocFileName("../../etc/passwd").contains("/"))
        assertFalse(safeDocFileName("../../etc/passwd").contains(".."))
    }
}
