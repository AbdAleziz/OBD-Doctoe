package com.obddoctor.data

import org.json.JSONObject
import java.io.File

/** بيانات الورشة التي تظهر في ترويسة تقرير PDF. */
data class WorkshopProfile(
    val name: String = "",
    val phone: String = "",
    val address: String = "",
    /** اسم الفني الذي يوقّع تقرير الإصلاح (يظهر في التقرير، وإن كان فارغاً تُترك سطراً للتوقيع). */
    val techName: String = "",
    /** وقت آخر تغيير للشعار (0 = لا شعار). يُستعمل أيضاً لإجبار الواجهة على إعادة تحميل الصورة. */
    val logoStamp: Long = 0L,
    /** عملة المستندات (عروض الأسعار والفواتير): تُنسخ داخل المستند عند إنشائه. */
    val currency: Currency = Currency.DEFAULT,
) {
    /** هل أُدخلت أي بيانات نصية؟ (الشعار وحده لا يحسب هنا) */
    val hasText: Boolean
        get() = name.isNotBlank() || phone.isNotBlank() || address.isNotBlank() || techName.isNotBlank()
}

/**
 * يحفظ بيانات الورشة في ملف JSON واحد داخل ذاكرة التطبيق الخاصة (لا تُرسل لأي جهة،
 * وتظهر فقط في التقارير التي يشاركها المستخدم بنفسه).
 */
class WorkshopStore(private val file: File) {

    @Synchronized
    fun load(): WorkshopProfile {
        if (!file.exists()) return WorkshopProfile()
        return runCatching { decode(file.readText(Charsets.UTF_8)) }.getOrElse { WorkshopProfile() }
    }

    /** يحفظ الملف بعد تنظيف النصوص، ويرجع القيمة المحفوظة فعلاً. */
    @Synchronized
    fun save(p: WorkshopProfile): WorkshopProfile {
        val clean = p.copy(
            name = Fields.line(p.name, Fields.MAX_NAME),
            phone = Fields.line(p.phone, PHONE_MAX),
            address = Fields.line(p.address, Fields.MAX_ADDRESS),
            techName = Fields.line(p.techName, Fields.MAX_NAME),
        )
        runCatching {
            file.parentFile?.mkdirs()
            file.writeText(encode(clean), Charsets.UTF_8)
        }
        return clean
    }

    /** محتوى ملف الورشة (نص JSON). */
    fun encode(p: WorkshopProfile): String {
        val o = JSONObject()
        o.put("name", p.name)
        o.put("phone", p.phone)
        o.put("address", p.address)
        o.put("tech", p.techName)
        o.put("logo", p.logoStamp)
        o.put("currency", p.currency.key)
        return o.toString()
    }

    /** يفكّ محتوى ملف الورشة. */
    fun decode(text: String): WorkshopProfile {
        val o = runCatching { JSONObject(text) }.getOrElse { return WorkshopProfile() }
        return WorkshopProfile(
            name = Fields.line(o.optString("name"), Fields.MAX_NAME),
            phone = Fields.line(o.optString("phone"), PHONE_MAX),
            address = Fields.line(o.optString("address"), Fields.MAX_ADDRESS),
            techName = Fields.line(o.optString("tech"), Fields.MAX_NAME),
            logoStamp = o.optLong("logo"),
            currency = Currency.of(o.optString("currency")),
        )
    }

    companion object {
        /** هاتف الورشة نص حر (قد يحوي رقمين)، فحدّه أوسع من هاتف الزبون. */
        const val PHONE_MAX = 40
    }
}
