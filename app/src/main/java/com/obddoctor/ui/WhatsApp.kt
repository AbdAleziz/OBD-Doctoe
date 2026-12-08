package com.obddoctor.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.obddoctor.R
import com.obddoctor.data.Phone
import java.io.File

/**
 * مشاركة سريعة عبر واتساب: التقرير_pdf إلى الزبون مباشرة.
 *
 * تُجرَّب حزمة واتساب أولاً، ثم واتساب للأعمال، ثم مُنتقي النظام.
 * الملف يُمرَّر عبر FileProvider (بأذن قراءة مؤقت) فلا يُكشف أي مسار خاص.
 */
object WhatsApp {

    /** حزمة واتساب العادية. */
    const val PACKAGE = "com.whatsapp"

    /** حزمة واتساب للأعمال. */
    const val PACKAGE_BUSINESS = "com.whatsapp.w4b"

    /** هل التطبيق مثبّت على الجهاز؟ */
    fun isInstalled(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    }.getOrDefault(false)

    /**
     * يفتح محادثة واتساب مع رقم الزبون (عبر wa.me).
     * يرجع false إن لم يكن واتساب مثبّتاً أو تعذّر الفتح.
     */
    fun openChat(context: Context, phone: String): Boolean {
        val link = Phone.waLink(phone) ?: return false
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
        when {
            isInstalled(context, PACKAGE) -> intent.setPackage(PACKAGE)
            isInstalled(context, PACKAGE_BUSINESS) -> intent.setPackage(PACKAGE_BUSINESS)
        }
        asActivityIntent(context, intent)
        return try {
            context.startActivity(intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: Exception) {
            false
        }
    }

    /** إضافة «مهمة جديدة» إن لم يكن السياق نشاطاً (لإظهار التطبيق من الخلفية). */
    private fun asActivityIntent(context: Context, intent: Intent) {
        if (context !is android.app.Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /**
     * يرسل نصاً إلى الزبون: بمحادثة مباشرة إن كان رقم صالح، وإلا فبمشاركة
     * نص عبر واتساب ثم مُنتقي النظام (لا يسقط التطبيق عند الفشل).
     *
     * @return true إن أُرسل أو فُتحت شاشة الإرسال.
     */
    fun sendText(context: Context, phone: String?, text: String): Boolean {
        val link = phone?.takeIf { it.isNotBlank() }?.let { Phone.waLink(it, text) }
        if (link != null) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link))
            when {
                isInstalled(context, PACKAGE) -> intent.setPackage(PACKAGE)
                isInstalled(context, PACKAGE_BUSINESS) -> intent.setPackage(PACKAGE_BUSINESS)
            }
            asActivityIntent(context, intent)
            return try {
                context.startActivity(intent)
                true
            } catch (e: ActivityNotFoundException) {
                false
            } catch (e: Exception) {
                false
            }
        }

        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        for (pkg in listOf(PACKAGE, PACKAGE_BUSINESS)) {
            if (!isInstalled(context, pkg)) continue
            val attempt = Intent(send).setPackage(pkg)
            asActivityIntent(context, attempt)
            try {
                context.startActivity(attempt)
                return true
            } catch (e: ActivityNotFoundException) {
                // نجرب الحزمة التالية ثم مُنتقي النظام
            }
        }

        val chooser = Intent.createChooser(send, context.getString(R.string.cs_share_chooser))
        asActivityIntent(context, chooser)
        return try {
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            Toast.makeText(context, R.string.wa_share_failed, Toast.LENGTH_SHORT).show()
            false
        }
    }

    /**
     * يشارك ملف PDF مع نص قصير عبر واتساب.
     * إن لم يكن واتساب مثبّتاً يفتح مُنتقي النظام (لا يسقط التطبيق).
     */
    fun sharePdf(context: Context, file: File, text: String, chooserTitle: String): Boolean {
        val uri = runCatching {
            FileProvider.getUriForFile(context, context.packageName + ".files", file)
        }.getOrNull() ?: return false

        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        for (pkg in listOf(PACKAGE, PACKAGE_BUSINESS)) {
            if (!isInstalled(context, pkg)) continue
            val attempt = Intent(send).setPackage(pkg)
            asActivityIntent(context, attempt)
            try {
                context.startActivity(attempt)
                return true
            } catch (e: ActivityNotFoundException) {
                // نجرب الحزمة التالية ثم مُنتقي النظام
            }
        }

        val chooser = Intent.createChooser(send, chooserTitle)
        asActivityIntent(context, chooser)
        return try {
            context.startActivity(chooser)
            true
        } catch (e: Exception) {
            Toast.makeText(context, R.string.wa_share_failed, Toast.LENGTH_SHORT).show()
            false
        }
    }
}
