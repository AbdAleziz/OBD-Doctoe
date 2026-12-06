package com.obddoctor.report

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.obddoctor.R
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** أبعاد صفحة A4 بالنقاط، وهوامش الصفحة. */
private const val W = 595
private const val H = 842
private const val MARGIN = 42f
private const val BOTTOM = H - MARGIN

/** كود عطل داخل التقرير: الكود، الشرح، الخطورة، والإجراء المقترح. */
data class ReportCode(
    val code: String,
    val title: String,
    val severity: String,
    val advice: String,
)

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
    val counters: List<Pair<Int, Int>> = emptyList(),
    val note: String = "",
)

/**
 * توليد تقرير PDF للفحص (للورشة أو عند بيع السيارة).
 *
 * يُبنى بـ PdfDocument المدمج في أندرويد (بلا مكتبات خارجية)، والنص العربي يُرسم
 * بمحرك النصوص الأصلي الذي يدعم التشكيل والاتجاه من اليمين لليسار.
 */
object PdfReport {
    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

    fun build(context: Context, data: ReportData): File {
        val w = Writer()
        w.newPage()

        // الترويسة
        w.rule()
        w.gap(4f)
        w.paint(
            Paint().apply {
                color = Color.BLACK
                textSize = 20f
                isAntiAlias = true
                textAlign = w.align
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            },
            context.getString(R.string.rep_title),
        )
        w.paint(
            Paint().apply {
                color = Color.DKGRAY
                textSize = 11f
                isAntiAlias = true
                textAlign = w.align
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
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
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
        if (data.freeze.isNotEmpty()) {
            w.section(context.getString(R.string.rep_freeze))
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

    /** يكتب الصفحات ويحرّك المؤشر، ويبدأ صفحة جديدة عند امتلاء الصفحة. */
    private class Writer {
        val pdf = PdfDocument()
        var pageNo = 0
        private var page: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        var y = MARGIN

        /** محاذاة النص: يمين في العربية ويسار في الإنجليزية. */
        val align: Paint.Align =
            if (Locale.getDefault().language.equals("en", ignoreCase = true)) {
                Paint.Align.LEFT
            } else {
                Paint.Align.RIGHT
            }

        fun newPage() {
            page?.let { pdf.finishPage(it) }
            pageNo++
            val p = pdf.startPage(PdfDocument.PageInfo.Builder(W, H, pageNo).create())
            page = p
            canvas = p.canvas
            y = MARGIN
        }

        /** ينهي الصفحة الحالية (شرط لازم قبل writeTo). */
        fun finish() {
            page?.let { pdf.finishPage(it) }
            page = null
            canvas = null
        }

        fun ensure(space: Float) {
            if (y + space > BOTTOM) newPage()
        }

        fun gap(amount: Float) {
            y += amount
        }

        fun rule() {
            ensure(12f)
            val c = canvas ?: return
            c.drawLine(MARGIN, y, W - MARGIN, y, Paint().apply { color = Color.LTGRAY; strokeWidth = 1f })
            y += 8f
        }

        fun paint(p: Paint, text: String) {
            ensure(p.textSize + 6f)
            val c = canvas ?: return
            if (align == Paint.Align.LEFT) {
                c.drawText(text, MARGIN, y + p.textSize, p)
            } else {
                c.drawText(text, W - MARGIN, y + p.textSize, p)
            }
            y += p.textSize + 5f
        }

        fun bodyPaint(): Paint = Paint().apply {
            color = Color.BLACK
            textSize = 11.5f
            isAntiAlias = true
            textAlign = align
        }

        fun headPaint(): Paint = Paint().apply {
            color = Color.rgb(21, 84, 120)
            textSize = 14f
            isAntiAlias = true
            textAlign = align
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }

        fun advicePaint(): Paint = Paint().apply {
            color = Color.DKGRAY
            textSize = 10.5f
            isAntiAlias = true
            textAlign = align
        }

        fun section(title: String) {
            gap(6f)
            ensure(30f)
            val c = canvas ?: return
            c.drawRect(MARGIN, y, W - MARGIN, y + 2f, Paint().apply { color = Color.rgb(21, 84, 120) })
            y += 6f
            wrap(headPaint(), title)
            gap(2f)
        }

        /**
         * يلفّ النص على أسطر بعرض الصفحة.
         *
         * كل سطر يُرسم بعرض [W] ناقص الهوامش، فلا يخرج أي نص عن الصفحة مهما طال.
         */
        fun wrap(p: Paint, text: String) {
            val maxWidth = W - 2 * MARGIN
            breakIntoLines(text, maxWidth) { p.measureText(it) }.forEach { line ->
                paint(p, line)
            }
        }
    }
}
