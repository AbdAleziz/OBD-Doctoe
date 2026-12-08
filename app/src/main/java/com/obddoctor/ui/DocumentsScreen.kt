package com.obddoctor.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.obddoctor.ObdViewModel
import com.obddoctor.R
import com.obddoctor.data.Currency
import com.obddoctor.data.DocumentMath
import com.obddoctor.data.DocumentRules
import com.obddoctor.data.DtcCodes
import com.obddoctor.data.Fields
import com.obddoctor.data.Ids
import com.obddoctor.data.LineKind
import com.obddoctor.data.Money
import com.obddoctor.data.MoneyParse
import com.obddoctor.data.WorkDocLimits
import com.obddoctor.data.WorkDocStatus
import com.obddoctor.data.WorkDocType
import com.obddoctor.data.WorkDocument
import com.obddoctor.data.WorkItem
import com.obddoctor.data.WorkLine
import com.obddoctor.report.QuotePdf
import com.obddoctor.report.ReportWorkshop
import com.obddoctor.report.WorkDocumentData

/**
 * مستندات الورشة: عروض الأسعار والفواتير.
 *
 * القائمة تصفّي بالنوع (كل/عروض/فواتير) وبالحالة، وكل مستند تُفتح محرّراً.
 * المستند الصادر لا يُعدَّل: التصحيح بإلغائه بسبب ثم مستند جديد.
 */
@Composable
fun DocumentsScreen(vm: ObdViewModel, vin: String? = null, onBack: () -> Unit) {
    val documents by vm.documents.collectAsStateWithLifecycle()
    var typeFilter by rememberSaveable { mutableStateOf("all") }
    var statusFilter by rememberSaveable { mutableStateOf("all") }
    var editing by remember { mutableStateOf<WorkDocument?>(null) }

    // مسودة جديدة: العملة تُنسخ من إعدادات الورشة، وبيانات الزبون من ملف السيارة إن وُجد
    fun newDraft(type: WorkDocType): WorkDocument {
        val vehicle = vin?.let { v -> vm.vehicles.value.firstOrNull { it.vin == v } }
        val now = System.currentTimeMillis()
        return WorkDocument(
            id = Ids.newId("qt", now),
            type = type,
            status = WorkDocStatus.DRAFT,
            number = null,
            vin = vin.orEmpty(),
            issuedAt = null,
            customerName = vehicle?.customerName.orEmpty(),
            customerPhone = vehicle?.customerPhone.orEmpty(),
            plate = vehicle?.plate.orEmpty(),
            vehicleTitle = vehicle?.title.orEmpty(),
            mileageKm = vehicle?.mileageKm ?: 0L,
            currency = vm.workshop.value.currency,
            items = emptyList(),
            discount = 0L,
            notes = "",
            validDays = null,
            sourceQuoteId = null,
            paidAt = null,
            voidedAt = null,
            voidReason = "",
        )
    }

    val shown = documents.filter { d ->
        (vin == null || d.vin.equals(vin, ignoreCase = true)) &&
            (typeFilter == "all" || d.type.key == typeFilter) &&
            (statusFilter == "all" || d.status.key == statusFilter)
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(stringResource(R.string.qt_title), onBack)

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { editing = newDraft(WorkDocType.QUOTE) },
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.qt_new_quote), fontSize = 14.sp) }
            Button(
                onClick = { editing = newDraft(WorkDocType.INVOICE) },
                shape = RoundedCornerShape(6.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Ink.surfaceHigh, contentColor = Ink.text),
                modifier = Modifier.weight(1f),
            ) { Text(stringResource(R.string.qt_new_invoice), fontSize = 14.sp) }
        }
        Spacer(Modifier.height(10.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceChip(
                stringResource(R.string.qt_filter_all), typeFilter == "all", Ink.accent,
                Modifier.weight(1f), compact = true,
            ) { typeFilter = "all" }
            ChoiceChip(
                stringResource(R.string.qt_filter_quotes), typeFilter == "quote", Ink.accent,
                Modifier.weight(1f), compact = true,
            ) { typeFilter = "quote" }
            ChoiceChip(
                stringResource(R.string.qt_filter_invoices), typeFilter == "invoice", Ink.accent,
                Modifier.weight(1f), compact = true,
            ) { typeFilter = "invoice" }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceChip(
                stringResource(R.string.qt_filter_all), statusFilter == "all", Ink.muted,
                Modifier.weight(1f), compact = true,
            ) { statusFilter = "all" }
            ChoiceChip(
                stringResource(R.string.qt_status_draft), statusFilter == "draft", Ink.muted,
                Modifier.weight(1f), compact = true,
            ) { statusFilter = "draft" }
            ChoiceChip(
                stringResource(R.string.qt_status_issued), statusFilter == "issued", Ink.muted,
                Modifier.weight(1f), compact = true,
            ) { statusFilter = "issued" }
            ChoiceChip(
                stringResource(R.string.qt_status_void), statusFilter == "void", Ink.muted,
                Modifier.weight(1f), compact = true,
            ) { statusFilter = "void" }
        }
        Spacer(Modifier.height(12.dp))

        if (shown.isEmpty()) {
            Card { Text(stringResource(R.string.qt_empty), fontSize = 14.sp, color = Ink.muted) }
        } else {
            shown.forEach { d ->
                val dup = d.number != null && documents.count { it.number == d.number } > 1
                Card(Modifier.padding(bottom = 10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            stringResource(
                                if (d.type == WorkDocType.QUOTE) R.string.qt_title_quote else R.string.qt_title_invoice,
                            ),
                            fontSize = 16.sp,
                            color = Ink.text,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        Pill(
                            stringResource(statusRes(d.status)),
                            statusColor(d.status),
                        )
                    }
                    if (!d.number.isNullOrBlank()) {
                        Text(
                            d.number,
                            fontSize = 14.sp,
                            color = Ink.accent,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    if (d.customerName.isNotBlank()) {
                        Text(
                            d.customerName,
                            fontSize = 13.sp,
                            color = Ink.textDim,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                    }
                    val total = DocumentMath.total(d)
                    if (total != null) {
                        Text(
                            stringResource(R.string.qt_total) + ": " +
                                Money.format(total, d.currency) + " " +
                                stringResource(
                                    if (d.currency == Currency.USD) R.string.qt_currency_usd else R.string.qt_currency_iqd,
                                ),
                            fontSize = 14.sp,
                            color = Ink.text,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (dup) {
                        Text(
                            stringResource(R.string.qt_dup_number_body),
                            fontSize = 12.sp,
                            color = Ink.warn,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    if (d.status == WorkDocStatus.VOID && d.voidReason.isNotBlank()) {
                        Text(
                            stringResource(R.string.qt_void_reason) + ": " + d.voidReason,
                            fontSize = 12.sp,
                            color = Ink.muted,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { editing = d },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(stringResource(R.string.qt_edit_title), fontSize = 14.sp, color = Ink.text) }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }

    editing?.let { doc ->
        DocumentEditor(
            doc = doc,
            vm = vm,
            onClose = { editing = null },
            onDeleted = { editing = null },
        )
    }
}

/** لون شارة الحالة. */
private fun statusColor(status: WorkDocStatus): androidx.compose.ui.graphics.Color = when (status) {
    WorkDocStatus.DRAFT -> Ink.muted
    WorkDocStatus.ISSUED -> Ink.accent
    WorkDocStatus.ACCEPTED -> Ink.ok
    WorkDocStatus.REJECTED -> Ink.bad
    WorkDocStatus.PAID -> Ink.ok
    WorkDocStatus.VOID -> Ink.bad
}

/** نص الحالة بلغة الواجهة. */
private fun statusRes(status: WorkDocStatus): Int = when (status) {
    WorkDocStatus.DRAFT -> R.string.qt_status_draft
    WorkDocStatus.ISSUED -> R.string.qt_status_issued
    WorkDocStatus.ACCEPTED -> R.string.qt_status_accepted
    WorkDocStatus.REJECTED -> R.string.qt_status_rejected
    WorkDocStatus.PAID -> R.string.qt_status_paid
    WorkDocStatus.VOID -> R.string.qt_status_void
}

/**
 * محرّر المستند: بيانات الزبون (نسخة) والشغلات والمبالغ، ثم الإصدار أو تغيير الحالة.
 */
@Composable
private fun DocumentEditor(
    doc: WorkDocument,
    vm: ObdViewModel,
    onClose: () -> Unit,
    onDeleted: () -> Unit,
) {
    val context = LocalContext.current
    var current by remember(doc.id) { mutableStateOf(doc) }
    var dirty by remember(doc.id) { mutableStateOf(false) }
    var error by remember(doc.id) { mutableStateOf<Int?>(null) }
    var confirmIssue by remember { mutableStateOf(false) }
    var voidReason by remember { mutableStateOf<String?>(null) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }

    val editable = DocumentRules.canEdit(current)
    val docNumber = current.number

    fun touch(block: (WorkDocument) -> WorkDocument) {
        current = block(current)
        dirty = true
        error = null
    }

    fun buildPdf(): java.io.File? {
        val ws = vm.workshop.value
        return QuotePdf.build(
            context,
            WorkDocumentData(
                document = current,
                workshop = ReportWorkshop(
                    name = ws.name,
                    phone = ws.phone,
                    address = ws.address,
                    logoPath = vm.workshopLogoFile()?.absolutePath,
                ),
                techName = ws.techName,
            ),
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        SubHeaderTitle(
            stringResource(
                if (current.type == WorkDocType.QUOTE) R.string.qt_title_quote else R.string.qt_title_invoice,
            ),
        ) {
            if (dirty) confirmDiscard = true else onClose()
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Pill(stringResource(statusRes(current.status)), statusColor(current.status))
            if (!docNumber.isNullOrBlank()) {
                Text(
                    docNumber,
                    fontSize = 15.sp,
                    color = Ink.accent,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }
        Spacer(Modifier.height(10.dp))

        // ------------------------------------------------ بيانات الزبون
        SectionTitle(stringResource(R.string.qt_customer_snapshot))
        Card {
            if (editable) {
                FormField(
                    current.customerName,
                    { touch { d -> d.copy(customerName = Fields.line(it, Fields.MAX_NAME)) } },
                    stringResource(R.string.qt_customer_name),
                )
                Spacer(Modifier.height(8.dp))
                FormField(
                    current.customerPhone,
                    { touch { d -> d.copy(customerPhone = Fields.phone(it)) } },
                    stringResource(R.string.qt_customer_phone),
                    keyboard = KeyboardType.Phone,
                )
                Spacer(Modifier.height(8.dp))
                FormField(
                    current.vehicleTitle,
                    { touch { d -> d.copy(vehicleTitle = Fields.line(it, Fields.MAX_NAME)) } },
                    stringResource(R.string.qt_vehicle_title),
                )
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FormField(
                        current.plate,
                        { touch { d -> d.copy(plate = Fields.line(it, Fields.MAX_PLATE)) } },
                        stringResource(R.string.qt_plate),
                        modifier = Modifier.weight(1f),
                    )
                    FormField(
                        if (current.mileageKm > 0L) current.mileageKm.toString() else "",
                        { touch { d -> d.copy(mileageKm = it.filter { c -> c.isDigit() }.take(9).toLongOrNull() ?: 0L) } },
                        stringResource(R.string.qt_mileage),
                        modifier = Modifier.weight(1f),
                        keyboard = KeyboardType.Number,
                    )
                }
            } else {
                // المستند الصادر: اللقطة ثابتة لا تُعدَّل
                InfoRow(stringResource(R.string.qt_customer_name), current.customerName)
                InfoRow(stringResource(R.string.qt_customer_phone), current.customerPhone, mono = true)
                InfoRow(stringResource(R.string.qt_vehicle_title), current.vehicleTitle)
                InfoRow(stringResource(R.string.qt_plate), current.plate, mono = true)
                if (current.mileageKm > 0L) {
                    InfoRow(stringResource(R.string.qt_mileage), current.mileageKm.toString(), mono = true)
                }
            }
        }

        // ------------------------------------------------------ العملة
        SectionTitle(stringResource(R.string.qt_currency))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceChip(
                stringResource(R.string.qt_currency_iqd),
                current.currency == Currency.IQD,
                Ink.accent,
                Modifier.weight(1f),
                compact = true,
            ) { touch { d -> d.copy(currency = Currency.IQD) } }
            ChoiceChip(
                stringResource(R.string.qt_currency_usd),
                current.currency == Currency.USD,
                Ink.accent,
                Modifier.weight(1f),
                compact = true,
            ) { touch { d -> d.copy(currency = Currency.USD) } }
        }

        // -------------------------------------------------- الشغلات
        SectionTitle(stringResource(R.string.qt_items_section))
        current.items.forEach { item ->
            ItemEditor(
                item = item,
                currency = current.currency,
                editable = editable,
                onChange = { updated -> touch { d -> d.copy(items = d.items.map { if (it.id == updated.id) updated else it }) } },
                onRemove = { touch { d -> d.copy(items = d.items.filter { it.id != item.id }) } },
            )
            Spacer(Modifier.height(8.dp))
        }
        if (current.items.size < WorkDocLimits.MAX_ITEMS) {
            OutlinedButton(
                onClick = {
                    val now = System.currentTimeMillis()
                    touch { d ->
                        d.copy(
                            items = d.items + WorkItem(
                                id = Ids.newId("qt", now),
                                title = "",
                                codes = emptyList(),
                                lines = listOf(
                                    WorkLine(
                                        id = Ids.newId("qt", now + 1),
                                        kind = LineKind.PART,
                                        description = "",
                                        qty = 1,
                                        unitPrice = 0L,
                                    ),
                                ),
                            ),
                        )
                    }
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.qt_add_item), fontSize = 14.sp, color = Ink.text) }
        } else {
            Text(
                stringResource(R.string.qt_err_limit),
                fontSize = 12.sp,
                color = Ink.warn,
            )
        }

        // ------------------------------------------------- الخصم والملاحظات
        Spacer(Modifier.height(12.dp))
        Card {
            FormField(
                if (current.discount > 0L) Money.formatPlain(current.discount, current.currency) else "",
                { text ->
                    val parsed = Money.parse(text, current.currency)
                    when (parsed) {
                        is MoneyParse.Ok -> touch { d -> d.copy(discount = parsed.amount) }
                        is MoneyParse.Invalid -> error = R.string.qt_err_price
                    }
                },
                stringResource(R.string.qt_discount_input),
                keyboard = KeyboardType.Number,
            )
            Spacer(Modifier.height(8.dp))
            FormField(
                current.validDays?.toString() ?: "",
                { text ->
                    touch { d ->
                        d.copy(
                            validDays = text.filter { c -> c.isDigit() }
                                .take(3)
                                .toIntOrNull()
                                ?.coerceIn(1, WorkDocLimits.MAX_VALID_DAYS),
                        )
                    }
                },
                stringResource(R.string.qt_valid_days),
                keyboard = KeyboardType.Number,
            )
            Spacer(Modifier.height(8.dp))
            FormField(
                current.notes,
                { touch { d -> d.copy(notes = Fields.multiline(it, WorkDocLimits.NOTES_MAX)) } },
                stringResource(R.string.qt_notes),
                singleLine = false,
                minLines = 2,
            )
        }

        // ------------------------------------------------------- المجاميع
        val subtotal = DocumentMath.subtotal(current)
        val total = DocumentMath.total(current)
        if (subtotal != null && total != null) {
            SectionTitle(stringResource(R.string.qt_totals_section))
            Card {
                InfoRow(
                    stringResource(R.string.qt_subtotal),
                    Money.format(subtotal, current.currency),
                    mono = true,
                )
                if (current.discount > 0L) {
                    InfoRow(
                        stringResource(R.string.qt_discount),
                        Money.format(current.discount, current.currency),
                        mono = true,
                    )
                }
                InfoRow(
                    stringResource(R.string.qt_total),
                    Money.format(total, current.currency),
                    mono = true,
                )
            }
        }

        error?.let { res ->
            Text(
                stringResource(res),
                fontSize = 13.sp,
                color = Ink.bad,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        notice?.let {
            Text(
                it,
                fontSize = 13.sp,
                color = Ink.ok,
                modifier = Modifier.padding(top = 8.dp),
            )
        }

        // ------------------------------------------------------- الإجراءات
        SectionTitle(stringResource(R.string.qt_edit_title))
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (editable) {
                Button(
                    onClick = {
                        vm.saveDocument(current) { saved ->
                            if (saved == null) {
                                error = R.string.qt_err_invalid
                            } else {
                                current = saved
                                dirty = false
                                notice = context.getString(R.string.qt_save)
                            }
                        }
                    },
                    shape = RoundedCornerShape(6.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Ink.accent, contentColor = Ink.bg),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.qt_save), fontSize = 15.sp) }

                OutlinedButton(
                    onClick = { confirmIssue = true },
                    enabled = DocumentRules.canIssue(current),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.qt_issue), fontSize = 15.sp, color = Ink.text) }
            }
            if (DocumentRules.canAccept(current)) {
                OutlinedButton(
                    onClick = {
                        vm.setDocumentStatus(current, WorkDocStatus.ACCEPTED) { updated ->
                            if (updated != null) current = updated
                        }
                    },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.qt_accept), fontSize = 15.sp, color = Ink.ok) }
            }
            if (DocumentRules.canReject(current)) {
                OutlinedButton(
                    onClick = {
                        vm.setDocumentStatus(current, WorkDocStatus.REJECTED) { updated ->
                            if (updated != null) current = updated
                        }
                    },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.qt_reject), fontSize = 15.sp, color = Ink.bad) }
            }
            if (DocumentRules.canMarkPaid(current)) {
                OutlinedButton(
                    onClick = {
                        vm.setDocumentStatus(current, WorkDocStatus.PAID) { updated ->
                            if (updated != null) current = updated
                        }
                    },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.qt_mark_paid), fontSize = 15.sp, color = Ink.ok) }
            }
            if (DocumentRules.canConvertToInvoice(current)) {
                OutlinedButton(
                    onClick = {
                        vm.convertQuoteToInvoice(current) { invoice ->
                            if (invoice != null) {
                                current = invoice
                                dirty = false
                            }
                        }
                    },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.qt_convert), fontSize = 15.sp, color = Ink.text) }
            }
            if (DocumentRules.pdfAllowed(current)) {
                OutlinedButton(
                    onClick = {
                        val file = buildPdf()
                        if (file == null) {
                            error = R.string.qt_no_pdf_void
                        } else {
                            sharePdf(context, file)
                        }
                    },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.qt_share_pdf), fontSize = 15.sp, color = Ink.text) }

                OutlinedButton(
                    onClick = {
                        val file = buildPdf()
                        if (file == null) {
                            error = R.string.qt_no_pdf_void
                        } else {
                            // نص الرسالة: رقم المستند واسم الورشة فقط، بلا مبالغ
                            val ws = vm.workshop.value
                            val text = listOf(ws.name, docNumber ?: "").filter { it.isNotBlank() }
                                .joinToString(" ")
                            WhatsApp.sharePdf(
                                context,
                                file,
                                text,
                                context.getString(R.string.qt_whatsapp),
                            )
                        }
                    },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.qt_whatsapp), fontSize = 15.sp, color = Ink.text) }
            }
            if (DocumentRules.canVoid(current)) {
                OutlinedButton(
                    onClick = { voidReason = "" },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.qt_void), fontSize = 15.sp, color = Ink.warn) }
            }
            if (DocumentRules.canDelete(current)) {
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(stringResource(R.string.qt_delete), fontSize = 15.sp, color = Ink.bad) }
            }
        }
        Spacer(Modifier.height(28.dp))
    }

    // ------------------------------------------------------ حوار الإصدار
    if (confirmIssue) {
        AlertDialog(
            onDismissRequest = { confirmIssue = false },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.qt_issue_confirm_title), color = Ink.text, fontSize = 19.sp) },
            text = {
                Text(stringResource(R.string.qt_issue_confirm_body), color = Ink.muted, fontSize = 15.sp)
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmIssue = false
                    vm.issueDocument(current) { issued ->
                        if (issued == null) {
                            error = R.string.qt_err_invalid
                        } else {
                            current = issued
                            dirty = false
                        }
                    }
                }) { Text(stringResource(R.string.qt_issue), color = Ink.accent, fontSize = 16.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmIssue = false }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 16.sp)
                }
            },
        )
    }

    // ------------------------------------------------------ حوار الإلغاء
    voidReason?.let { reason ->
        var text by remember { mutableStateOf(reason) }
        AlertDialog(
            onDismissRequest = { voidReason = null },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.qt_void_reason), color = Ink.text, fontSize = 19.sp) },
            text = {
                FormField(
                    text,
                    { text = Fields.line(it, WorkDocLimits.NOTES_MAX) },
                    stringResource(R.string.qt_void_reason),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val reasonText = text
                    voidReason = null
                    vm.voidDocument(current, reasonText) { updated ->
                        if (updated == null) {
                            error = R.string.qt_err_invalid
                        } else {
                            current = updated
                            dirty = false
                        }
                    }
                }) { Text(stringResource(R.string.qt_void), color = Ink.warn, fontSize = 16.sp) }
            },
            dismissButton = {
                TextButton(onClick = { voidReason = null }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 16.sp)
                }
            },
        )
    }

    // ------------------------------------------------------ حوار الحذف
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.qt_delete), color = Ink.text, fontSize = 19.sp) },
            text = {
                Text(
                    stringResource(R.string.qt_unsaved_body),
                    color = Ink.muted,
                    fontSize = 15.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteDocument(current) { ok ->
                        if (ok) onDeleted() else error = R.string.qt_err_invalid
                    }
                }) { Text(stringResource(R.string.qt_delete), color = Ink.bad, fontSize = 16.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 16.sp)
                }
            },
        )
    }

    // ------------------------------------------- حوار التغييرات غير المحفوظة
    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            containerColor = Ink.surface,
            title = { Text(stringResource(R.string.qt_unsaved_title), color = Ink.text, fontSize = 19.sp) },
            text = {
                Text(stringResource(R.string.qt_unsaved_body), color = Ink.muted, fontSize = 15.sp)
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onClose()
                }) { Text(stringResource(R.string.qt_discard), color = Ink.bad, fontSize = 16.sp) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDiscard = false }) {
                    Text(stringResource(R.string.cancel), color = Ink.text, fontSize = 16.sp)
                }
            },
        )
    }
}

/**
 * محرّر شغلة واحدة: عنوانها وأكوادها وبنودها.
 *
 * كل بند يُدخل بمبلغ نقدي: يُحلَّل وتُعرض قيمته، والمبلغ غير الصالح يُرفض
 * برسالة (لا يتحول إلى صفر).
 */
@Composable
private fun ItemEditor(
    item: WorkItem,
    currency: Currency,
    editable: Boolean,
    onChange: (WorkItem) -> Unit,
    onRemove: () -> Unit,
) {
    var title by remember(item.id) { mutableStateOf(item.title) }
    var codes by remember(item.id) { mutableStateOf(item.codes.joinToString(", ")) }
    var codeError by remember(item.id) { mutableStateOf(false) }

    Card {
        if (editable) {
            FormField(
                title,
                {
                    title = Fields.line(it, WorkDocLimits.TITLE_MAX)
                    onChange(item.copy(title = title))
                },
                stringResource(R.string.qt_item_title),
            )
            Spacer(Modifier.height(8.dp))
            FormField(
                codes,
                {
                    val raw = it
                    val parts = raw.split(',').map { p -> p.trim() }.filter { p -> p.isNotEmpty() }
                    val bad = parts.any { p -> !DtcCodes.isValid(p) }
                    codeError = bad
                    if (!bad && parts.size <= WorkDocLimits.MAX_CODES_PER_ITEM) {
                        codes = parts.joinToString(", ")
                        onChange(item.copy(codes = parts.map { p -> DtcCodes.normalize(p)!! }))
                    }
                },
                stringResource(R.string.qt_item_codes),
            )
            if (codeError) {
                Text(
                    stringResource(R.string.qt_err_code),
                    fontSize = 12.sp,
                    color = Ink.bad,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        } else {
            Text(item.title, fontSize = 16.sp, color = Ink.text)
            if (item.codes.isNotEmpty()) {
                Text(
                    stringResource(R.string.qt_codes_label) + ": " + item.codes.joinToString(" , "),
                    fontSize = 12.sp,
                    color = Ink.muted,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        item.lines.forEach { line ->
            LineEditor(
                line = line,
                currency = currency,
                editable = editable,
                onChange = { updated ->
                    onChange(item.copy(lines = item.lines.map { if (it.id == updated.id) updated else it }))
                },
                onRemove = {
                    onChange(item.copy(lines = item.lines.filter { it.id != line.id }))
                },
            )
        }
        if (editable && item.lines.size < WorkDocLimits.MAX_LINES_PER_ITEM) {
            OutlinedButton(
                onClick = {
                    val now = System.currentTimeMillis()
                    onChange(
                        item.copy(
                            lines = item.lines + WorkLine(
                                id = Ids.newId("qt", now),
                                kind = LineKind.PART,
                                description = "",
                                qty = 1,
                                unitPrice = 0L,
                            ),
                        ),
                    )
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.qt_add_line), fontSize = 13.sp, color = Ink.text) }
        }
        if (editable) {
            TextButton(onClick = onRemove) {
                Text(stringResource(R.string.qt_remove_item), fontSize = 13.sp, color = Ink.bad)
            }
        }
    }
}

/** بند واحد: النوع والوصف والكمية والسعر. */
@Composable
private fun LineEditor(
    line: WorkLine,
    currency: Currency,
    editable: Boolean,
    onChange: (WorkLine) -> Unit,
    onRemove: () -> Unit,
) {
    var desc by remember(line.id) { mutableStateOf(line.description) }
    var qty by remember(line.id) { mutableStateOf(line.qty.toString()) }
    var price by remember(line.id) { mutableStateOf(Money.formatPlain(line.unitPrice, currency)) }
    var priceError by remember(line.id) { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ChoiceChip(
                stringResource(R.string.qt_kind_part),
                line.kind == LineKind.PART,
                Ink.accent,
                Modifier.weight(1f),
                compact = true,
            ) {
                if (editable) onChange(line.copy(kind = LineKind.PART))
            }
            ChoiceChip(
                stringResource(R.string.qt_kind_labor),
                line.kind == LineKind.LABOR,
                Ink.accent,
                Modifier.weight(1f),
                compact = true,
            ) {
                if (editable) onChange(line.copy(kind = LineKind.LABOR))
            }
            if (editable) {
                TextButton(onClick = onRemove) {
                    Text(stringResource(R.string.qt_remove_line), fontSize = 12.sp, color = Ink.bad)
                }
            }
        }
        if (editable) {
            FormField(
                desc,
                {
                    desc = Fields.line(it, WorkDocLimits.DESCRIPTION_MAX)
                    onChange(line.copy(description = desc))
                },
                stringResource(R.string.qt_line_desc),
            )
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FormField(
                    qty,
                    {
                        qty = it.filter { c -> c.isDigit() }.take(3)
                        val parsed = qty.toIntOrNull()
                        if (parsed != null && parsed in 1..WorkDocLimits.MAX_QTY) {
                            onChange(line.copy(qty = parsed))
                        }
                    },
                    stringResource(R.string.qt_line_qty),
                    modifier = Modifier.weight(1f),
                    keyboard = KeyboardType.Number,
                )
                FormField(
                    price,
                    {
                        price = it
                        val parsed = Money.parse(it, currency)
                        priceError = parsed is MoneyParse.Invalid
                        if (parsed is MoneyParse.Ok) onChange(line.copy(unitPrice = parsed.amount))
                    },
                    stringResource(R.string.qt_line_price),
                    modifier = Modifier.weight(1f),
                    keyboard = KeyboardType.Number,
                )
            }
            if (priceError) {
                Text(
                    stringResource(R.string.qt_err_price),
                    fontSize = 12.sp,
                    color = Ink.bad,
                )
            }
        } else {
            Text(
                stringResource(R.string.qt_line_desc) + ": " + line.description,
                fontSize = 14.sp,
                color = Ink.textDim,
            )
            Text(
                stringResource(R.string.qt_line_qty) + ": " + line.qty + "  " +
                    stringResource(R.string.qt_line_price) + ": " + Money.formatPlain(line.unitPrice, currency),
                fontSize = 13.sp,
                color = Ink.muted,
            )
        }
    }
}
