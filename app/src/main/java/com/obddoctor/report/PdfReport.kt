package com.obddoctor.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.obddoctor.R
import com.obddoctor.data.FuelTrimRecord
import com.obddoctor.data.WorkshopLogo
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** ضلع صندوق شعار الورشة في الترويسة بالنقاط (~2 سم). */
private const val LOGO_SIZE = 56f

/** كود عطل داخل التقرير: الكود، الشرح، الخطورة، والإجراء المقترح. */
data class ReportCode(
    val code: String,
    val title: String,
    val severity: String,
    val advice: String,
)

/** بيانات الورشة في ترويسة التقرير. [logoPath] مسار ملف الشعار إن وُجد. */
data class ReportWorkshop(
    val name: String = "",
    val phone: String = "",
    val address: String = "",
    val logoPath: String? = null,
) {
    /** هل فيها ما يستحق ترويسة خاصة؟ */
    val isPresent: Boolean
        get() = name.isNotBlank() || phone.isNotBlank() || address.isNotBlank() || logoPath != null
}

/** بيانات الزبون وأمر العمل. [status] نص المرحلة جاهزاً بلغة التقرير (فارغ = لا مرحلة). */
data class ReportJob(
    val customerName: String = "",
    val customerPhone: String = "",
    val status: String = "",
    val techNotes: String = "",
    val workDone: String = "",
) {
    val isPresent: Boolean
        get() = customerName.isNotBlank() || customerPhone.isNotBlank() || status.isNotBlank() ||
            techNotes.isNotBlank() || workDone.isNotBlank()
}

/** كل ما يُطبع في تقرير الفحص. */
data class ReportData(
    val carTitle: String,
    val vin: String,
    val details: List<Pair<String, String>> = emptyList(),
    val generatedAt: Long = System.currentTimeMillis(),
    val inspection: String = "",
    val mil: Boolean = false,
    /** هل عُرفت حالة لمبة المحرك فعلاً؟ false = لم تُقرأ الأعطال بعد أو فشلت القراءة. */
    val milKnown: Boolean = true,
    /** هل قُرئت الأكواد فعلاً؟ false = لا نكتب «لا توجد أكواد» لأن الغياب ليس تأكيداً بخلو السيارة. */
    val codesRead: Boolean = true,
    val dtcCount: Int? = null,
    val codes: List<ReportCode> = emptyList(),
    val readiness: List<Pair<Int, Int>> = emptyList(),
    val freeze: List<Pair<String, String>> = emptyList(),
    /** الكود الذي سجّل إطار التجميد (مثل P0171)؛ فارغ إن لم يُقرأ. */
    val freezeCode: String = "",
    val counters: List<Pair<Int, Int>> = emptyList(),
    /** نتيجة تحليل تعديل الوقود المحفوظة لهذه السيارة (إن وُجدت). */
    val fuelTrim: FuelTrimRecord? = null,
    val note: String = "",
    val workshop: ReportWorkshop? = null,
    val job: ReportJob? = null,
)

/**
 * توليد تقرير PDF للفحص (للورشة أو عند بيع السيارة).
 *
 * يُبنى بـ PdfDocument المدمج في أندرويد (بلا مكتبات خارجية)، والنص العربي يُرسم
 * بالمحرك الأصلي الذي يدعم التشكيل والاتجاه من اليمين لليسار، بخط عربي مضمّن
 * (انظر [ArabicFont]) كي يخرج التقرير متطابقاً على كل الأجهزة.
 */
object PdfReport {
    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun build(context: Context, data: ReportData): File {
        val w = PdfWriter(context)
        w.newPage()

        // الترويسة: بهوية الورشة إن وُجدت، وإلا الترويسة العامة
        w.rule()
        w.gap(4f)
        val ws = data.workshop?.takeIf { it.isPresent }
        if (ws != null) workshopHeader(context, w, ws)
        w.paint(
            Paint().apply {
                color = Color.BLACK
                textSize = if (ws != null) 17f else 20f
                isAntiAlias = true
                textAlign = w.align
                typeface = w.bold
            },
            context.getString(R.string.rep_title),
        )
        w.paint(
            Paint().apply {
                color = Color.DKGRAY
                textSize = 11f
                isAntiAlias = true
                textAlign = w.align
                typeface = w.regular
            },
            "OBD Doctor - " + STAMP.format(Instant.ofEpochMilli(data.generatedAt).atZone(ZoneId.systemDefault())),
        )
        w.gap(6f)
        w.rule()

        // معلومات السيارة
        w.section(context.getString(R.string.rep_car_info))
        val body = w.bodyPaint()
        val head = w.headPaint()
        w.wrap(head, if (data.carTitle.isNotBlank()) data.carTitle else context.getString(R.string.rep_unknown_car))
        if (data.vin.isNotBlank()) w.wrap(body, context.getString(R.string.rep_vin) + data.vin)
        data.details.forEach { (label, value) ->
            if (value.isNotBlank()) w.wrap(body, label + ": " + value)
        }

        // الزبون وأمر العمل
        data.job?.takeIf { it.isPresent }?.let { j ->
            w.section(context.getString(R.string.rep_job_section))
            if (j.customerName.isNotBlank()) w.wrap(body, context.getString(R.string.rep_customer) + ": " + j.customerName)
            if (j.customerPhone.isNotBlank()) w.wrap(body, context.getString(R.string.rep_customer_phone) + ": " + j.customerPhone)
            if (j.status.isNotBlank()) w.wrap(body, context.getString(R.string.rep_job_status) + ": " + j.status)
            if (j.techNotes.isNotBlank()) w.wrap(body, context.getString(R.string.rep_tech_notes) + ": " + j.techNotes)
            if (j.workDone.isNotBlank()) w.wrap(body, context.getString(R.string.rep_work_done) + ": " + j.workDone)
        }

        // حالة الفحص
        w.section(context.getString(R.string.rep_inspection_state))
        w.wrap(body, context.getString(R.string.rep_readiness) + data.inspection)
        w.wrap(
            body,
            context.getString(R.string.rep_mil) +
                context.getString(
                    when {
                        !data.milKnown -> R.string.report_na
                        data.mil -> R.string.rep_mil_on
                        else -> R.string.rep_mil_off
                    },
                ),
        )
        data.dtcCount?.let { w.wrap(body, context.getString(R.string.rep_dtc_count) + it) }

        // رموز الأعطال
        w.section(context.getString(R.string.rep_dtc_codes) + data.codes.size + ")")
        if (!data.codesRead) {
            // الأكواد لم تُقرأ: نقول ذلك صراحةً بدل تقرير «سيارة بلا أعطال» كاذب
            w.paint(body, context.getString(R.string.report_na))
        } else if (data.codes.isEmpty()) {
            w.paint(body, context.getString(R.string.rep_no_codes))
        } else {
            data.codes.forEach { c ->
                // عنوان العطل قد يكون طويلاً: نبدأه في صفحة جديدة إن لم يبق مكان لسطر
                w.ensure(28f)
                val titlePaint = Paint(body).apply {
                    typeface = w.bold
                    color = severityColor(c.severity)
                }
                w.wrap(titlePaint, c.code + " - " + c.title)
                if (c.advice.isNotBlank()) {
                    w.wrap(w.advicePaint(), c.advice)
                }
            }
        }

        // جاهزية الفحوصات
        if (data.readiness.isNotEmpty()) {
            w.section(context.getString(R.string.rep_readiness_monitors))
            data.readiness.forEach { (name, st) ->
                w.wrap(body, context.getString(name) + ": " + statusText(context, st))
            }
        }

        // إطار التجميد
        if (data.freeze.isNotEmpty() || data.freezeCode.isNotBlank()) {
            w.section(context.getString(R.string.rep_freeze))
            if (data.freezeCode.isNotBlank()) {
                w.wrap(body, context.getString(R.string.freeze_trigger_code) + ": " + data.freezeCode)
            }
            data.freeze.forEach { (name, value) ->
                w.wrap(body, name + ": " + value)
            }
        }

        // عدادات الأداء
        if (data.counters.isNotEmpty()) {
            w.section(context.getString(R.string.rep_counters))
            data.counters.forEach { (name, value) ->
                w.wrap(body, context.getString(name) + ": " + value)
            }
        }

        // تحليل تعديل الوقود
        data.fuelTrim?.let { FuelTrimReport.write(context, w, it, R.string.rep_fueltrim_section) }

        // ملاحظة ختامية
        w.gap(8f)
        w.rule()
        w.wrap(
            w.advicePaint(),
            data.note.ifBlank { context.getString(R.string.rep_note) },
        )

        val dir = File(context.filesDir, "reports").apply { mkdirs() }
        val file = File(dir, "obd_report_" + data.generatedAt + ".pdf")
        // PdfDocument.writeTo يرمي IllegalStateException إن بقيت صفحة مفتوحة: نُنهي الأخيرة أولاً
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

    /** اسم الورشة وهاتفها وعنوانها، والشعار في جهة البداية (يمين في العربية، يسار في الإنجليزية). */
    private fun workshopHeader(context: Context, w: PdfWriter, ws: ReportWorkshop) {
        // لا نستدعي recycle(): PdfDocument يسجّل أوامر الرسم ويستعمل الصورة عند writeTo لا عند drawBitmap،
        // فتحريرها قبل الكتابة يسقط التطبيق. الشعار ≤320px فتركه للـ GC آمن.
        val logo: Bitmap? = ws.logoPath?.let { WorkshopLogo.load(File(it)) }
        if (logo != null) w.logo(logo, LOGO_SIZE)
        if (ws.name.isNotBlank()) {
            w.wrap(
                Paint().apply {
                    color = Color.rgb(21, 84, 120)
                    textSize = 20f
                    isAntiAlias = true
                    textAlign = w.align
                    typeface = w.bold
                },
                ws.name,
            )
        }
        val small = w.bodyPaint()
        if (ws.phone.isNotBlank()) w.wrap(small, context.getString(R.string.rep_ws_phone) + ": " + ws.phone)
        if (ws.address.isNotBlank()) w.wrap(small, context.getString(R.string.rep_ws_address) + ": " + ws.address)
        w.endLogo()
        w.gap(4f)
        w.rule()
    }

    private fun severityColor(severity: String): Int = when (severity.uppercase()) {
        "H" -> Color.rgb(176, 42, 32)
        "L" -> Color.rgb(32, 110, 54)
        else -> Color.rgb(150, 100, 10)
    }

    private fun statusText(context: Context, st: Int): String = when (st) {
        2 -> context.getString(R.string.rep_status_ready)
        1 -> context.getString(R.string.rep_status_not_ready)
        else -> context.getString(R.string.rep_status_unsupported)
    }
}
