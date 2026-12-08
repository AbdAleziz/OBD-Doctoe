package com.obddoctor.data

import java.util.Locale

/**
 * كاتب ملفات CSV لإحصائيات الورشة.
 *
 * ملفان منفصلان، كل واحد جدول واحد (لا خلط بين الجدولين):
 *  - أشهر الورشة: month,received,completed,avg_repair_hours,median_repair_hours,repair_n,excluded_n
 *  - أكواد الورشة: code,count,title
 *
 * القواعد:
 *  - ترميز UTF-8 بلا BOM، وأرقام لاتينية، وفاصلة عشرية نقطة.
 *  - اقتباس RFC 4180: الخانة تُقتبس إن احتوت فاصلة أو علامة اقتباس أو سطراً جديداً،
 *    وعلامة الاقتباس داخلها تُضاعَف.
 *  - خانة نصية تبدأ بـ = أو + أو - أو @ تُسبق بعلامة عليا (') حتى لا يقرأها
 *    برنامج الجداول معادلة.
 *  - القيمة الغائبة تُكتب خانة فارغة، لا صفراً.
 *  - لا بيانات شخصية إطلاقاً: لا اسم زبون ولا هاتف ولا لوحة ولا رقم هيكل —
 *    أرقام مجمّعة وأكواد فقط.
 */
object StatsCsv {

    /** عنوان جدول الشهور. */
    const val MONTHS_HEADER = "month,received,completed,avg_repair_hours,median_repair_hours,repair_n,excluded_n"

    /** عنوان جدول الأكواد. */
    const val CODES_HEADER = "code,count,title"

    /** الحروف التي تجعل برنامج الجداول يظن الخانة معادلة. */
    private const val FORMULA_STARTERS = "=+-@\t\r"

    /** ميلي ثانية في الساعة. */
    private const val MILLIS_PER_HOUR = 3_600_000L

    /**
     * نص جدول الشهور.
     *
     * كل صف شهر: مفتاح الشهر ثم الأرقام. القيمة الغائبة (شهر بلا بيانات، أو شهر
     * بلا مدد إصلاح) تُكتب خانة فارغة لا صفراً.
     */
    fun monthsCsv(rows: List<MonthStats>): String {
        val sb = StringBuilder()
        sb.appendLine(MONTHS_HEADER)
        for (r in rows) {
            val cells = ArrayList<String>(7)
            cells += escapeText(r.month)
            cells += r.received?.toString() ?: ""
            cells += r.completed?.toString() ?: ""
            cells += r.avgRepairMs?.let { hoursText(it) } ?: ""
            cells += r.medianRepairMs?.let { hoursText(it) } ?: ""
            cells += r.n?.toString() ?: ""
            cells += r.excluded?.toString() ?: ""
            sb.appendLine(cells.joinToString(","))
        }
        return sb.toString()
    }

    /** نص جدول الأكواد: الكود ثم عدده ثم وصفه (فارغ إن لم يُعرف الكود). */
    fun codesCsv(rows: List<CodeStat>): String {
        val sb = StringBuilder()
        sb.appendLine(CODES_HEADER)
        for (r in rows) {
            val cells = ArrayList<String>(3)
            cells += escapeText(r.code)
            cells += r.count.toString()
            cells += escapeText(r.title ?: "")
            sb.appendLine(cells.joinToString(","))
        }
        return sb.toString()
    }

    /**
     * يهيّئ خانة نصية للكتابة في CSV.
     *
     * - خانة تبدأ بـ = أو + أو - أو @ أو Tab أو CR تُسبق بعلامة عليا (') (حماية من معادلات الجداول).
     * - خانة فيها فاصلة أو علامة اقتباس أو سطر جديد تُقتبس، وعلامة الاقتباس تُضاعَف.
     */
    fun escapeText(value: String): String {
        val guarded = if (value.isNotEmpty() && FORMULA_STARTERS.indexOf(value[0]) >= 0) {
            "'" + value
        } else {
            value
        }
        val needsQuotes = guarded.any { it == ',' || it == '"' || it == '\r' || it == '\n' }
        return if (needsQuotes) "\"" + guarded.replace("\"", "\"\"") + "\"" else guarded
    }

    /**
     * عدد الساعات بمنزلة عشرتين: أرقام لاتينية وفاصلة عشرية نقطة.
     *
     * الحساب كله بأعداد صحيحة (لا Double): مئتان من الساعة تُحسب من الميلي ثانية.
     */
    fun hoursText(millis: Long): String {
        val negative = millis < 0
        val m = if (negative) -millis else millis
        val hundredths = (m / MILLIS_PER_HOUR) * 100 + (m % MILLIS_PER_HOUR) * 100 / MILLIS_PER_HOUR
        val sign = if (negative) "-" else ""
        return sign + String.format(Locale.US, "%d.%02d", hundredths / 100, hundredths % 100)
    }

    /**
     * اسم ملف آمن: الحروف والأرقام والنقطة والشرطة والشرطة السفلية فقط،
     * وكل ما عداه يُستبدل بشرطة سفلية.
     */
    fun sanitizeName(name: String): String {
        val sb = StringBuilder(name.length)
        for (ch in name) {
            val ok = (ch in 'A'..'Z') || (ch in 'a'..'z') || (ch in '0'..'9') ||
                ch == '.' || ch == '_' || ch == '-'
            sb.append(if (ok) ch else '_')
        }
        return sb.toString()
    }

    /** اسم ملف جدول الشهور: workshop_months_yyyy-MM.csv */
    fun monthsFileName(month: String): String = "workshop_months_" + sanitizeName(month) + ".csv"

    /** اسم ملف جدول الأكواد: workshop_codes_yyyy-MM.csv */
    fun codesFileName(month: String): String = "workshop_codes_" + sanitizeName(month) + ".csv"
}
