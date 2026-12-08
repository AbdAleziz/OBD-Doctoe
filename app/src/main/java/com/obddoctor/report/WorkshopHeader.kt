package com.obddoctor.report

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import com.obddoctor.R
import com.obddoctor.data.WorkshopLogo
import java.io.File

/** ضلع شعار الورشة في الترويسة (نقاط). */
internal const val WORKSHOP_LOGO_SIZE = 52f

/**
 * ترويسة الورشة: الشعار واسم الورشة وهاتفها وعنوانها.
 *
 * مشتركة بين تقرير الإصلاح وتقرير عرض السعر/الفاتورة، فتبقى الترويسة
 * واحدة في الشكل والخطوط. (تقرير الفحص له ترويسة مختلفة بنصوصها.)
 */
fun workshopHeader(context: Context, w: PdfWriter, ws: ReportWorkshop) {
    // لا نستدعي recycle(): PdfDocument يسجّل أوامر الرسم ويستعمل الصورة عند writeTo
    // لا عند drawBitmap، فتحريرها قبل الكتابة يسقط التطبيق.
    val logo: Bitmap? = ws.logoPath?.let { WorkshopLogo.load(File(it)) }
    if (logo != null) w.logo(logo, WORKSHOP_LOGO_SIZE)
    if (ws.name.isNotBlank()) {
        w.wrap(
            Paint().apply {
                color = Color.rgb(21, 84, 120)
                textSize = 19f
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
    w.gap(2f)
    w.rule()
}
