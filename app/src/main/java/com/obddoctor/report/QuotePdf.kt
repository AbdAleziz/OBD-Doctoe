package com.obddoctor.report

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import com.obddoctor.R
import com.obddoctor.data.Currency
import com.obddoctor.data.DocumentMath
import com.obddoctor.data.LineKind
import com.obddoctor.data.Money
import com.obddoctor.data.VehicleStore
import com.obddoctor.data.WorkDocument
import com.obddoctor.data.WorkDocType
import com.obddoctor.obd.DtcDb
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** كل ما يُطبع في مستند ورشة (عرض سعر أو فاتورة). */
data class WorkDocumentData(
    val document: WorkDocument,
    /** بيانات الورشة للترويسة. */
    val workshop: ReportWorkshop? = null,
    /** اسم الفني الذي يوقّع المستند. */
    val techName: String = "",
    val generatedAt: Long = System.currentTimeMillis(),
)

/**
 * توليد PDF لعرض سعر أو فاتورة.
 *
 * يُبنى بـ PdfWriter المدمج (بلا مكتبات خارجية) والخط العربي المضمّن.
 * الترتيب: الترويسة ← العنوان والرقم والتاريخ ← الزبون والسيارة ← شغلات
 * المستند (كل شغلة بجدول بنودها) ← المجاميع ← حالة الدفع ← الملاحظات ←
 * الفني والتوقيع ← التذييل.
 *
 * لا يُبنى PDF لمسودة ولا لمستند ملغى (يرجع null: الواجهة تعرّف السبب).
 */
object QuotePdf {

    /** تاريخ ووقت (للترويسة والتذييل). */
    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /** تاريخ فقط (لتاريخ الإصدار). */
    private val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

    /** حجم خط الجدول. */
    private const val TABLE_TEXT = 10.5f

    /**
     * يبني ملف PDF للمستند، ويرجع null إن لم يُسمح بPDF (مسودة أو ملغى).
     *
     * الملف يُنشأ من جديد عند كل طلب (لا نسخة قديمة تُعرض)، واسمه من رقم
     * المستند فقط: بلا اسم زبون ولا هاتف.
     */
    fun build(context: Context, data: WorkDocumentData): File? {
        val doc = data.document
        if (!com.obddoctor.data.DocumentRules.pdfAllowed(doc)) return null

        val w = PdfWriter(context)
        w.footer = context.getString(R.string.qt_footer, doc.number.orEmpty())
        w.newPage()

        // ---------------------------------------------------------- الترويسة
        val ws = data.workshop?.takeIf { it.isPresent }
        if (ws != null) {
            workshopHeader(context, w, ws)
        } else {
            w.rule()
        }

        // ------------------------------------------- عنوان المستند ورقمه
        w.paint(
            Paint().apply {
                color = Color.BLACK
                textSize = 17f
                isAntiAlias = true
                textAlign = w.align
                typeface = w.bold
            },
            context.getString(
                if (doc.type == WorkDocType.QUOTE) R.string.qt_title_quote else R.string.qt_title_invoice,
            ),
        )
        val body = w.bodyPaint()
        if (!doc.number.isNullOrBlank()) {
            w.wrap(body, context.getString(R.string.qt_label_number) + ": " + doc.number)
        }
        doc.issuedAt?.let { issued ->
            w.wrap(
                body,
                context.getString(R.string.qt_label_issue_date) + ": " +
                    DATE.format(Instant.ofEpochMilli(issued).atZone(ZoneId.systemDefault())),
            )
            doc.validDays?.let { days ->
                w.wrap(
                    body,
                    context.getString(R.string.qt_label_valid_until, days.toString()),
                )
            }
        }
        w.gap(4f)

        // -------------------------------------------------- الزبون والسيارة
        customerBlock(context, w, doc)
        w.gap(2f)

        // ------------------------------------------ الشغلات وجداول بنودها
        doc.items.forEach { item ->
            itemBlock(context, w, doc, item)
        }

        // ------------------------------------------------------- المجاميع
        totalsBlock(context, w, doc)
        w.gap(2f)

        // ------------------------------------------------------ حالة الدفع
        if (doc.type == WorkDocType.INVOICE) {
            w.section(context.getString(R.string.qt_payment_section))
            if (doc.paidAt != null) {
                w.wrap(
                    body,
                    context.getString(
                        R.string.qt_paid_at,
                        DATE.format(Instant.ofEpochMilli(doc.paidAt).atZone(ZoneId.systemDefault())),
                    ),
                )
            } else {
                w.wrap(body, context.getString(R.string.qt_not_paid))
            }
        }

        // ------------------------------------------------------- الملاحظات
        if (doc.notes.isNotBlank()) {
            w.section(context.getString(R.string.qt_notes_section))
            w.wrap(body, doc.notes)
        }

        // ---------------------------------------------------- الفني والتوقيع
        w.section(context.getString(R.string.qt_tech_section))
        val name = data.techName.ifBlank { context.getString(R.string.qt_tech_blank) }
        w.wrap(body, context.getString(R.string.qt_tech_name) + ": " + name)
        w.gap(20f)
        w.wrap(body, context.getString(R.string.qt_signature) + ": " + "_".repeat(28))

        // ------------------------------------------------------------- الملف
        val dir = File(context.filesDir, "reports").apply { mkdirs() }
        val file = uniqueFile(dir, doc.number)
        w.finish()
        try {
            FileOutputStream(file).use { out ->
                w.pdf.writeTo(out)
            }
        } finally {
            w.pdf.close()
        }
        return file
    }

    /** الزبون والسيارة من اللقطة (لا من الملف الحالي): VIN يُخفى لسيارة يدوية. */
    private fun customerBlock(context: Context, w: PdfWriter, doc: WorkDocument) {
        w.section(context.getString(R.string.qt_customer_section))
        val body = w.bodyPaint()
        if (doc.customerName.isNotBlank()) {
            w.wrap(body, context.getString(R.string.qt_customer_name) + ": " + doc.customerName)
        }
        if (doc.customerPhone.isNotBlank()) {
            w.wrap(body, context.getString(R.string.qt_customer_phone) + ": " + doc.customerPhone)
        }
        if (doc.vehicleTitle.isNotBlank()) {
            w.wrap(body, context.getString(R.string.qt_vehicle_title) + ": " + doc.vehicleTitle)
        }
        if (doc.plate.isNotBlank()) {
            w.wrap(body, context.getString(R.string.qt_plate) + ": " + doc.plate)
        }
        if (doc.mileageKm > 0L) {
            w.wrap(body, context.getString(R.string.qt_mileage) + ": " + doc.mileageKm.toString())
        }
        // رقم الهيكل يظهر للسيارة الحقيقية فقط: السيارة اليدوية بلا رقم هيكل.
        if (doc.vin.isNotBlank() && !VehicleStore.isManual(doc.vin)) {
            w.wrap(body, context.getString(R.string.qt_vin) + ": " + doc.vin)
        }
    }

    /** شغلة واحدة: عنوانها وأكوادها وجدول بنودها ومجموعها. */
    private fun itemBlock(
        context: Context,
        w: PdfWriter,
        doc: WorkDocument,
        item: com.obddoctor.data.WorkItem,
    ) {
        w.section(item.title)
        val body = w.bodyPaint()
        if (item.codes.isNotEmpty()) {
            val codesText = item.codes.joinToString(" , ") { code ->
                val title = DtcDb.find(code)?.title?.takeIf { it.isNotBlank() }
                if (title == null) code else code + " — " + title
            }
            w.wrap(w.advicePaint(), context.getString(R.string.qt_codes_label) + ": " + codesText)
        }

        val rtl = w.align == Paint.Align.RIGHT
        val bounds = DocTableLayout.columnBounds(rtl)
        val widths = DocTableLayout.widths
        val headerPaint = Paint().apply {
            color = Color.rgb(21, 84, 120)
            textSize = TABLE_TEXT
            isAntiAlias = true
            textAlign = w.align
            typeface = w.bold
        }
        val cellPaint = Paint().apply {
            color = Color.BLACK
            textSize = TABLE_TEXT
            isAntiAlias = true
            textAlign = w.align
            typeface = w.regular
        }
        val measure = { s: String -> cellPaint.measureText(s) }

        var headerPage = -1
        val headerCells = listOf(
            context.getString(R.string.qt_col_desc) to widths[0],
            context.getString(R.string.qt_col_kind) to widths[1],
            context.getString(R.string.qt_col_qty) to widths[2],
            context.getString(R.string.qt_col_price) to widths[3],
            context.getString(R.string.qt_col_total) to widths[4],
        )

        fun drawHeader() {
            val top = w.y
            var y = top
            headerCells.forEachIndexed { i, cell ->
                y = maxOf(y, w.columnAt(headerPaint, cell.first, bounds[i], cell.second, top))
            }
            w.y = y
            w.rule()
        }

        item.lines.forEach { line ->
            val total = DocumentMath.lineTotal(line) ?: 0L
            val cells = listOf(
                line.description to widths[0],
                context.getString(
                    if (line.kind == LineKind.PART) R.string.qt_kind_part else R.string.qt_kind_labor,
                ) to widths[1],
                line.qty.toString() to widths[2],
                Money.formatPlain(line.unitPrice, doc.currency) to widths[3],
                Money.formatPlain(total, doc.currency) to widths[4],
            )
            val need = DocTableLayout.rowHeight(cells, TABLE_TEXT, measure)
            val headerNeed = if (headerPage == w.pageNo) 0f else DocTableLayout.headerHeight(TABLE_TEXT)
            w.ensure(need + headerNeed)
            if (headerPage != w.pageNo) {
                drawHeader()
                headerPage = w.pageNo
                if (w.y + need > PAGE_BOTTOM) {
                    w.newPage()
                    drawHeader()
                    headerPage = w.pageNo
                }
            }
            val top = w.y
            var y = top
            cells.forEachIndexed { i, cell ->
                y = maxOf(y, w.columnAt(cellPaint, cell.first, bounds[i], cell.second, top))
            }
            w.y = y
        }

        val itemTotal = DocumentMath.itemTotal(item)
        if (itemTotal != null) {
            w.gap(2f)
            val totalText = context.getString(R.string.qt_item_total) + ": " +
                Money.formatPlain(itemTotal, doc.currency)
            w.wrap(Paint(body).apply { typeface = w.bold }, totalText)
        }
        w.gap(6f)
    }

    /** المجموع الفرعي والخصم (إن وُجد) والإجمالي بالعملة. */
    private fun totalsBlock(context: Context, w: PdfWriter, doc: WorkDocument) {
        val subtotal = DocumentMath.subtotal(doc) ?: return
        w.section(context.getString(R.string.qt_totals_section))
        val body = w.bodyPaint()
        w.wrap(body, context.getString(R.string.qt_subtotal) + ": " + Money.format(subtotal, doc.currency))
        if (doc.discount > 0L) {
            w.wrap(
                body,
                context.getString(R.string.qt_discount) + ": " + Money.format(doc.discount, doc.currency),
            )
        }
        val total = DocumentMath.total(doc) ?: return
        w.wrap(
            Paint(body).apply { typeface = w.bold },
            context.getString(R.string.qt_total) + ": " + Money.format(total, doc.currency) +
                " " + currencyName(context, doc.currency),
        )
    }

    /** اسم العملة بالعربية (من الموارد). */
    private fun currencyName(context: Context, currency: Currency): String = context.getString(
        if (currency == Currency.USD) R.string.qt_currency_usd else R.string.qt_currency_iqd,
    )

    /**
     * ملف المستند: من رقمه فقط (بلا اسم زبون ولا هاتف).
     *
     * إن وُجد ملف بنفس الاسم (رقمان متطابقان بعد دمج نسخة) لا يُطمس أحدهما:
     * يُضاف رقم تسلسلي للاسم الجديد.
     */
    private fun uniqueFile(dir: File, number: String?): File {
        val base = com.obddoctor.data.safeDocFileName(number.orEmpty())
        var file = File(dir, base + ".pdf")
        var i = 2
        while (file.exists()) {
            file = File(dir, base + "_" + i + ".pdf")
            i++
        }
        return file
    }
}
