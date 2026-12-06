package com.obddoctor

import android.content.Context
import java.util.Locale

/**
 * لغة الواجهة: عربية أو إنجليزية.
 *
 * تُحفظ اللغة المختارة في ذاكرة التطبيق، وتُطبَّق في MainActivity عبر تغيير
 * الـ Configuration قبل بناء الواجهة، فتعمل على كل إصدارات أندرويد (26+)
 * بلا الحاجة إلى مكتبة AppCompat.
 */
object LocalePrefs {
    private const val PREFS = "dash"
    private const val KEY = "lang"

    /** اللغة المحفوظة ("ar" أو "en")، أو null إن لم تُختر بعد (فتتبع لغة النظام). */
    fun saved(context: Context): String? =
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
        }.getOrNull()

    /** يحفظ اللغة المختارة. */
    fun save(context: Context, tag: String) {
        runCatching {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).apply()
        }
    }

    /** اللغة الفعلية المستخدمة الآن. */
    fun current(): String = Locale.getDefault().language

    /** هل الواجهة بالإنجليزية؟ */
    fun isEnglish(): Boolean = current().equals("en", ignoreCase = true)
}
