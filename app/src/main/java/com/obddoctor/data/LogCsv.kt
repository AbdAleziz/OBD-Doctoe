package com.obddoctor.data

import com.obddoctor.obd.Pid
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * صيغة ملف تسجيل الجلسات (CSV): سطر عنوان واحد ثم سطر لكل عيّنة.
 *
 * الأعمدة: الزمن منذ بدء الجلسة بالثواني، ثم الوقت المحلي، ثم قيمة واحدة لكل حساس مسجَّل.
 * الصيغة مقصود أن تُفتح مباشرة في Excel أو NumPy بلا تجهيز.
 */
object LogCsv {
    const val TIME_COL = "elapsed_s"
    const val CLOCK_COL = "clock"

    private val CLOCK: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    private val ZONE: ZoneId = ZoneId.systemDefault()

    fun clockOf(millis: Long): String =
        CLOCK.format(Instant.ofEpochMilli(millis).atZone(ZONE))

    /** سطر العنوان: اسم الحساس ووحدته بالإنجليزية (أوضح في الجداول وبلا مشاكل ترميز). */
    fun header(pids: List<Pid>): String {
        val cols = ArrayList<String>(pids.size + 2)
        cols += TIME_COL
        cols += CLOCK_COL
        pids.forEach { cols += it.name + (if (it.unit.isEmpty()) "" else " " + it.unit.replace("°", "deg")) }
        return cols.joinToString(",")
    }

    /** سطر عيّنة واحدة. الحقول الفارغة تعني أن الحساس لم تتوفر له قراءة في تلك اللحظة. */
    fun row(elapsedMs: Long, values: Map<Pid, Float>, pids: List<Pid>, clock: String): String {
        val cells = ArrayList<String>(pids.size + 2)
        cells += String.format(Locale.US, "%.3f", elapsedMs / 1000f)
        cells += clock
        pids.forEach { p ->
            val v = values[p]
            cells += if (v == null) "" else fmt(v)
        }
        return cells.joinToString(",")
    }

    /** رقم بلا أصفار زائدة ودون فاصلة عشرية إن كانت قيمته صحيحة. */
    fun fmt(v: Float): String =
        String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')

    /** يعيد بناء العيّنات من نص CSV. أعمدة القيم تُفهم من ترتيب الحساسات المعطى. */
    fun parse(text: String, pids: List<Pid>): List<LogSample> {
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.size < 2) return emptyList()
        val out = ArrayList<LogSample>(lines.size - 1)
        for (i in 1 until lines.size) {
            val cells = lines[i].split(',')
            if (cells.size < 2) continue
            val sec = cells[0].toFloatOrNull() ?: continue
            val vals = HashMap<String, Float>(pids.size)
            pids.forEachIndexed { idx, p ->
                val cell = cells.getOrNull(idx + 2) ?: return@forEachIndexed
                val v = cell.toFloatOrNull() ?: return@forEachIndexed
                vals[p.name] = v
            }
            out += LogSample((sec * 1000f).toLong(), vals)
        }
        return out
    }
}
