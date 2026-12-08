package com.obddoctor.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.util.Locale

/** عرض صفحة A4 بالنقاط (210 مم). */
internal const val PAGE_W = 595

/** ارتفاع صفحة A4 بالنقاط (297 مم). */
internal const val PAGE_H = 842

/** هامش الصفحة (نقاط). */
internal const val PAGE_MARGIN = 42f

/** آخر سطر يُكتب فيه على الصفحة (نقاط). */
internal const val PAGE_BOTTOM = PAGE_H - PAGE_MARGIN

/**
 * كاتب صفحات PDF: يفتح صفحة جديدة عند امتلاء المحتوى، ويحرّك مؤشراً رأسياً.
 *
 * يُستعمل في تقرير الفحص وفي تقرير قبل/بعد الإصلاح، فبقيت قواعد الكتابة
 * (الهوامش، الاتجاه، الألوان) في مكان واحد.
 */
class PdfWriter(private val context: Context) {

    val pdf = PdfDocument()

    /** رقم الصفحة الحالية (يبدأ من 1). */
    var pageNo = 0
        private set

    /** المؤشر الرأسي: مكان السطر التالي (نقاط من أعلى الصفحة). */
    var y = PAGE_MARGIN
        internal set

    private var page: PdfDocument.Page? = null
    private var canvas: Canvas? = null

    /** إزاحة النص عن جهة البداية لإفساح مكان الشعار (0 = لا شعار). */
    private var inset = 0f
    private var logoBottom = 0f

    /** محاذاة النص: يمين في العربية ويسار في الإنجليزية. */
    val align: Paint.Align =
        if (Locale.getDefault().language.equals("en", ignoreCase = true)) {
            Paint.Align.LEFT
        } else {
            Paint.Align.RIGHT
        }

    /** الخط العادي المضمّن (عربي). */
    val regular: Typeface = ArabicFont.regular(context)

    /** الخط العريض المضمّن (عربي). */
    val bold: Typeface = ArabicFont.bold(context)

    /** يبدأ صفحة جديدة (ينهي السابقة بعد رسم تذييلها). */
    fun newPage() {
        endPage()
        pageNo++
        val p = pdf.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNo).create())
        page = p
        canvas = p.canvas
        y = PAGE_MARGIN
    }

    /** ينهي الصفحة الحالية (شرط لازم قبل writeTo). */
    fun finish() {
        endPage()
        page = null
        canvas = null
    }

    /** يضمن وجود مساحة [space] على الصفحة، وإلا بدأ صفحة جديدة. */
    fun ensure(space: Float) {
        if (y + space > PAGE_BOTTOM) newPage()
    }

    /** ينزل المؤشر بمقدار [amount] نقطة. */
    fun gap(amount: Float) {
        y += amount
    }

    /** خط أفقي فاصل. */
    fun rule() {
        ensure(12f)
        val c = canvas ?: return
        c.drawLine(PAGE_MARGIN, y, PAGE_W - PAGE_MARGIN, y, Paint().apply { color = Color.LTGRAY; strokeWidth = 1f })
        y += 8f
    }

    /** ملوّن مستطيل (يُستعمل لخلفيات العناوين وأحكام الإصلاح). */
    fun fillRect(left: Float, top: Float, right: Float, bottom: Float, color: Int) {
        val c = canvas ?: return
        c.drawRect(left, top, right, bottom, Paint().apply { this.color = color })
    }

    /** ملوّن مستطيل بزوايا دائرية. */
    fun fillRoundRect(left: Float, top: Float, right: Float, bottom: Float, radius: Float, color: Int) {
        val c = canvas ?: return
        c.drawRoundRect(RectF(left, top, right, bottom), radius, radius, Paint().apply { this.color = color })
    }

    /** يرسم نصاً سطراً واحداً عند المؤشر الحالي. */
    fun paint(p: Paint, text: String) {
        ensure(p.textSize + 6f)
        val c = canvas ?: return
        if (align == Paint.Align.LEFT) {
            c.drawText(text, PAGE_MARGIN + inset, y + p.textSize, p)
        } else {
            c.drawText(text, PAGE_W - PAGE_MARGIN - inset, y + p.textSize, p)
        }
        y += p.textSize + 5f
    }

    /** يرسم الشعار في جهة البداية بنسبته الأصلية داخل مربع [size]، ويزيح النص بجانبه. */
    fun logo(bmp: Bitmap, size: Float) {
        val c = canvas ?: return
        if (bmp.width <= 0 || bmp.height <= 0) return
        val k = minOf(size / bmp.width, size / bmp.height)
        val bw = bmp.width * k
        val bh = bmp.height * k
        val left = if (align == Paint.Align.LEFT) PAGE_MARGIN else PAGE_W - PAGE_MARGIN - bw
        c.drawBitmap(bmp, null, RectF(left, y, left + bw, y + bh), Paint(Paint.FILTER_BITMAP_FLAG))
        inset = bw + 12f
        logoBottom = y + bh
    }

    /** ينهي كتلة الشعار: يلغي الإزاحة وينزل المؤشر تحت الشعار إن كان أطول من النص. */
    fun endLogo() {
        inset = 0f
        if (y < logoBottom) y = logoBottom
        logoBottom = 0f
    }

    /** خط النص العادي. */
    fun bodyPaint(): Paint = Paint().apply {
        color = Color.BLACK
        textSize = 11.5f
        isAntiAlias = true
        textAlign = align
        typeface = regular
    }

    /** خط العناوين الفرعية. */
    fun headPaint(): Paint = Paint().apply {
        color = Color.rgb(21, 84, 120)
        textSize = 14f
        isAntiAlias = true
        textAlign = align
        typeface = bold
    }

    /** خط الملاحظات. */
    fun advicePaint(): Paint = Paint().apply {
        color = Color.DKGRAY
        textSize = 10.5f
        isAntiAlias = true
        textAlign = align
        typeface = regular
    }

    /** عنوان قسم: خط ملوّن فوق سطر خفيف. */
    fun section(title: String) {
        gap(6f)
        ensure(30f)
        val c = canvas ?: return
        c.drawRect(PAGE_MARGIN, y, PAGE_W - PAGE_MARGIN, y + 2f, Paint().apply { color = Color.rgb(21, 84, 120) })
        y += 6f
        wrap(headPaint(), title)
        gap(2f)
    }

    /**
     * يلفّ النص على أسطر بعرض الصفحة.
     *
     * كل سطر يُرسم بعرض [PAGE_W] ناقص الهوامش، فلا يخرج أي نص عن الصفحة مهما طال.
     */
    fun wrap(p: Paint, text: String) {
        val maxWidth = PAGE_W - 2 * PAGE_MARGIN - inset
        breakIntoLines(text, maxWidth) { p.measureText(it) }.forEach { line ->
            paint(p, line)
        }
    }

    /**
     * نص داخل عمود: يُلفّ على عرض [width] ويُرسم بمحاذاة [paint] near [right].
     * يُستعمل في جدول «قبل / بعد» حيث يبقى كل عمود في مكانه.
     */
    fun column(p: Paint, text: String, right: Float, width: Float) {
        breakIntoLines(text, width) { p.measureText(it) }.forEach { line ->
            ensure(p.textSize + 4f)
            val c = canvas ?: return
            when (p.textAlign) {
                Paint.Align.LEFT -> c.drawText(line, right - width, y + p.textSize, p)
                Paint.Align.CENTER -> c.drawText(line, right - width / 2f, y + p.textSize, p)
                else -> c.drawText(line, right, y + p.textSize, p)
            }
            y += p.textSize + 3f
        }
    }

    /**
     * يرسم نصاً في وسط الصفحة عند ارتفاع محدد (بلا تحريك المؤشر).
     * يُستعمل في شريط حكم الإصلاح.
     */
    fun paintCentered(p: Paint, text: String, baseline: Float) {
        val c = canvas ?: return
        c.drawText(text, PAGE_W / 2f, baseline, p)
    }

    /**
     * نص داخل عمود عند ارتفاع محدد (بلا تحريك المؤشر): لصفوف الجدول.
     * يرجع الارتفاع بعد آخر سطر في العمود.
     */
    fun columnAt(p: Paint, text: String, right: Float, width: Float, top: Float): Float {
        var yy = top
        breakIntoLines(text, width) { p.measureText(it) }.forEach { line ->
            val c = canvas ?: return yy
            when (p.textAlign) {
                Paint.Align.LEFT -> c.drawText(line, right - width, yy + p.textSize, p)
                Paint.Align.CENTER -> c.drawText(line, right - width / 2f, yy + p.textSize, p)
                else -> c.drawText(line, right, yy + p.textSize, p)
            }
            yy += p.textSize + 3f
        }
        return yy
    }

    /**
     * تذييل الصفحة: نص يُرسم أسفل كل صفحة، و{page} مكانه يُملأ برقم الصفحة.
     * null = بلا تذييل.
     */
    var footer: String? = null

    /** ينهي الصفحة الحالية بعد رسم التذييل (رقم الصفحة معروف عندها). */
    private fun endPage() {
        val c = canvas
        val template = footer
        if (c != null && template != null) {
            val p = Paint().apply {
                color = Color.GRAY
                textSize = 9f
                isAntiAlias = true
                textAlign = align
                typeface = regular
            }
            val text = template.replace("{page}", pageNo.toString())
            val y0 = PAGE_H - 20f
            if (align == Paint.Align.LEFT) {
                c.drawText(text, PAGE_MARGIN, y0, p)
            } else {
                c.drawText(text, PAGE_W - PAGE_MARGIN, y0, p)
            }
        }
        page?.let { pdf.finishPage(it) }
    }
}
