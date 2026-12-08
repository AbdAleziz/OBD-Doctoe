package com.obddoctor.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import java.io.File
import java.io.FileOutputStream

/**
 * شعار الورشة: يُقرأ من صورة يختارها المستخدم، ويُصغَّر ويُحفظ PNG داخل ذاكرة التطبيق.
 * التصغير يحمي الذاكرة (صورة كاميرا 12 ميجابكسل لا تُحمَّل كاملة) ويبقي ملف PDF خفيفاً.
 */
object WorkshopLogo {
    /** أكبر ضلع للشعار المحفوظ بالبكسل: يكفي للطباعة الواضحة بحجم ~2 سم. */
    const val MAX_SIDE = 320

    /** أكبر حجم لملف الصورة الأصلية نقبله (تفادي ملفات ضخمة أو تالفة). */
    private const val MAX_BYTES = 16L * 1024 * 1024

    /** يستورد الصورة من [uri] إلى [dest]. يرجع true عند النجاح، ولا يرمي استثناءً أبداً. */
    fun import(context: Context, uri: Uri, dest: File): Boolean = runCatching {
        val resolver = context.contentResolver

        // 1) نقرأ الأبعاد فقط لنحسب نسبة التصغير دون تحميل الصورة
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // decodeStream يرجع null دائماً مع inJustDecodeBounds، فنتحقق من فتح المصدر لا من الناتج
        val probe = resolver.openInputStream(uri) ?: return false
        probe.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

        // 2) نفكّ الترميز بتصغير تقريبي (قوى 2)
        val sample = sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE)
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = resolver.openInputStream(uri)?.use { s ->
            // حدّ للحجم: نقرأ من مصدر محدود فلا نستهلك ذاكرة بلا سقف
            BitmapFactory.decodeStream(LimitedInput(s, MAX_BYTES), null, opts)
        } ?: return false

        // 3) تصغير دقيق إلى MAX_SIDE مع حفظ النسبة
        val scaled = scaleToFit(decoded, MAX_SIDE)
        dest.parentFile?.mkdirs()
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        FileOutputStream(tmp).use { scaled.compress(Bitmap.CompressFormat.PNG, 100, it) }
        if (scaled !== decoded) scaled.recycle()
        decoded.recycle()
        // استبدال ذرّي تقريباً: لا نترك شعاراً نصف مكتوب إن انقطعت العملية
        if (dest.exists()) dest.delete()
        tmp.renameTo(dest)
    }.getOrDefault(false)

    /** يحمّل الشعار المحفوظ، أو null إن لم يوجد أو كان تالفاً. */
    fun load(file: File): Bitmap? =
        if (!file.exists()) null else runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()

    /** أصغر قوة للعدد 2 تُبقي أكبر ضلع بعد القسمة غير أصغر من [target]. */
    internal fun sampleSize(w: Int, h: Int, target: Int): Int {
        var s = 1
        val big = maxOf(w, h)
        while (big / (s * 2) >= target) s *= 2
        return s
    }

    private fun scaleToFit(b: Bitmap, side: Int): Bitmap {
        val big = maxOf(b.width, b.height)
        if (big <= side) return b
        val k = side.toFloat() / big
        return Bitmap.createScaledBitmap(
            b,
            (b.width * k).toInt().coerceAtLeast(1),
            (b.height * k).toInt().coerceAtLeast(1),
            true,
        )
    }

    /** مصدر قراءة يفشل إن تجاوز عدد البايتات المسموح، فيُلغى الاستيراد بدل أن يستهلك الذاكرة. */
    private class LimitedInput(private val src: java.io.InputStream, private val limit: Long) : java.io.InputStream() {
        private var read = 0L
        override fun read(): Int {
            val b = src.read()
            if (b >= 0 && ++read > limit) throw java.io.IOException("too large")
            return b
        }
        override fun read(buf: ByteArray, off: Int, len: Int): Int {
            val n = src.read(buf, off, len)
            if (n > 0) {
                read += n
                if (read > limit) throw java.io.IOException("too large")
            }
            return n
        }
        override fun close() = src.close()
    }
}
