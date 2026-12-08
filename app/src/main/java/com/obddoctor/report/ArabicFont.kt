package com.obddoctor.report

import android.content.Context
import android.graphics.Typeface

/**
 * الخط العربي المضمّن في التطبيق (Noto Naskh Arabic).
 *
 * يُستعمل في تقارير PDF لأن محرك النصوص في أندرويد يعتمد على خط النظام
 * العربي، وقد يختلف شكله بين الأجهزة أو ينقص في بعض الأجهزة.
 * الخط المضمّن يضمن تشكيلاً واتجاهاً موحّدين لكل ورشة.
 *
 * إن تعذّر تحميل الخط (ملف ناقص مثلاً) نرجع للخط الافتراضي بدل أن يسقط التقرير.
 */
object ArabicFont {

    /** مسار الخط العادي في الأصول. */
    private const val REGULAR = "fonts/NotoNaskhArabic-Regular.ttf"

    /** مسار الخط العريض في الأصول. */
    private const val BOLD = "fonts/NotoNaskhArabic-Bold.ttf"

    @Volatile private var regular: Typeface? = null
    @Volatile private var bold: Typeface? = null

    /** الخط العادي (يُحمَّل مرة واحدة). */
    fun regular(context: Context): Typeface {
        regular?.let { return it }
        val loaded = load(context, REGULAR) ?: Typeface.DEFAULT
        regular = loaded
        return loaded
    }

    /** الخط العريض (يُحمَّل مرة واحدة). */
    fun bold(context: Context): Typeface {
        bold?.let { return it }
        val loaded = load(context, BOLD) ?: Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        bold = loaded
        return loaded
    }

    /** يقرأ الخط من الأصول، ويرجع null إن لم يوجد أو تلف. */
    private fun load(context: Context, path: String): Typeface? = runCatching {
        Typeface.createFromAsset(context.assets, path)
    }.getOrNull()
}
