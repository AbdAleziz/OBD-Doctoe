package com.obddoctor.ui

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import com.obddoctor.R
import java.io.File

/**
 * مشاركة ملف من ذاكرة التطبيق عبر تطبيقات الهاتف.
 * الملف يُمرَّر عبر FileProvider (بأذن قراءة مؤقت) فلا يُكشف أي مسار خاص.
 */
fun shareFile(context: Context, file: File, mime: String, chooserTitle: String) {
    try {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, chooserTitle))
    } catch (e: Exception) {
        Toast.makeText(context, R.string.log_share_failed, Toast.LENGTH_SHORT).show()
    }
}

/** مشاركة ملف تسجيل الجلسات بصيغة CSV. */
fun shareCsv(context: Context, file: File) =
    shareFile(context, file, "text/csv", context.getString(R.string.log_share_csv))

/** مشاركة تقرير الفحص بصيغة PDF. */
fun sharePdf(context: Context, file: File) =
    shareFile(context, file, "application/pdf", context.getString(R.string.report_share))

/** مشاركة نص عادي (وصف أكواد مثلاً). */
fun sharePlainText(context: Context, text: String, title: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(send, title))
}
