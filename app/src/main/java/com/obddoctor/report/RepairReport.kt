package com.obddoctor.report

import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import com.obddoctor.R
import com.obddoctor.data.BatteryResult
import com.obddoctor.data.ChecklistItem
import com.obddoctor.data.ChecklistRun
import com.obddoctor.data.ChecklistStatus
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.FuelTrimRecord
import com.obddoctor.obd.BatteryJudge
import com.obddoctor.obd.BatteryRating
import com.obddoctor.obd.Pid
import com.obddoctor.obd.TrimStep
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** ألوان حكم الإصلاح. */
private val VERDICT_OK = Color.rgb(46, 125, 50)
private val VERDICT_BAD = Color.rgb(192, 57, 43)
private val VERDICT_NEUTRAL = Color.rgb(96, 110, 120)

/** لون البند غير السليم في قائمة الفحص. */
private val NOT_OK_COLOR = Color.rgb(176, 42, 32)

/** كل ما يُطبع في تقرير «قبل / بعد الإصلاح». */
data class RepairReportData(
    val before: FaultSnapshot,
    val after: FaultSnapshot,
    val comparison: RepairComparison,
    /** معلومات السيارة: الصنع، الموديل، السنة، رقم الهيكل، اللوحة، المسافة. */
    val vehicle: List<Pair<String, String>> = emptyList(),
    val workshop: ReportWorkshop? = null,
    val job: ReportJob? = null,
    /** نتيجة قائمة الفحص (إن وُجدت) مع بنودها. */
    val checklist: ChecklistRun? = null,
    val checklistItems: List<ChecklistItem> = emptyList(),
    /** نتيجة اختبار البطارية والمولد (إن وُجدت). */
    val battery: BatteryResult? = null,
    /** نتيجة تحليل تعديل الوقود (إن وُجدت). */
    val fuelTrim: FuelTrimRecord? = null,
    /** مقارنة تعديل الوقود قبل الإصلاح وبعده (إن وُجد قياسان موسومان). */
    val trimCompare: TrimCompare? = null,
    /** مقارنة البطارية قبل الإصلاح وبعده (إن وُجد قياسان موسومان). */
    val batteryCompare: BatteryCompare? = null,
    /** اسم الفني الذي يوقّع التقرير. */
    val techName: String = "",
    val generatedAt: Long = System.currentTimeMillis(),
)

/**
 * تقرير PDF «قبل / بعد الإصلاح»: وثيقة تُعطى للزبون إثباتاً بأن العطل عولج.
 *
 * يُبنى بـ PdfDocument المدمج (بلا مكتبات خارجية) والخط العربي مضمّن في
 * الأصول، والصفحة A4، ويبدأ بصفحة جديدة تلقائياً إن طال المحتوى.
 */
object RepairReport {
    private val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun build(context: Context, data: RepairReportData): File {
        val w = PdfWriter(context)
        w.footer = context.getString(R.string.rep2_footer)
        w.newPage()

        // ---------------------------------------------------------- الترويسة
        val ws = data.workshop?.takeIf { it.isPresent }
        if (ws != null) {
            workshopHeader(context, w, ws)
        } else {
            w.rule()
        }
        w.paint(
            Paint().apply {
                color = Color.BLACK
                textSize = 18f
                isAntiAlias = true
                textAlign = w.align
                typeface = w.bold
            },
            context.getString(R.string.rep2_title),
        )
        w.paint(
            Paint().apply {
                color = Color.DKGRAY
                textSize = 11f
                isAntiAlias = true
                textAlign = w.align
                typeface = w.regular
            },
            STAMP.format(Instant.ofEpochMilli(data.generatedAt).atZone(ZoneId.systemDefault())),
        )
        w.gap(8f)

        // ------------------------------------------------------ حكم الإصلاح
        verdictBlock(context, w, data.comparison)

        // ------------------------------------- مقارنة القياسات قبل / بعد
        beforeAfterBlock(context, w, data)

        // ---------------------------------------------------- معلومات السيارة
        w.section(context.getString(R.string.rep2_vehicle))
        val body = w.bodyPaint()
        data.vehicle.forEach { (label, value) ->
            if (value.isNotBlank()) w.wrap(body, label + ": " + value)
        }
        if (data.vehicle.isEmpty()) {
            w.wrap(body, context.getString(R.string.report_na))
        }

        // ------------------------------------------------------ الزبون والشغل
        data.job?.takeIf { it.isPresent }?.let { j ->
            w.section(context.getString(R.string.rep_job_section))
            if (j.customerName.isNotBlank()) w.wrap(body, context.getString(R.string.rep_customer) + ": " + j.customerName)
            if (j.status.isNotBlank()) w.wrap(body, context.getString(R.string.rep_job_status) + ": " + j.status)
            if (j.techNotes.isNotBlank()) w.wrap(body, context.getString(R.string.rep_tech_notes) + ": " + j.techNotes)
            if (j.workDone.isNotBlank()) w.wrap(body, context.getString(R.string.rep_work_done) + ": " + j.workDone)
        }

        // ----------------------------------------------------- أكواد الأعطال
        codesBlock(context, w, data.comparison)

        // --------------------------------------------------------- القيم الحية
        liveBlock(context, w, data)

        // ------------------------------------------------ البطارية والمولد
        data.battery?.let { batteryBlock(context, w, it) }

        // -------------------------------------------- تحليل تعديل الوقود
        data.fuelTrim?.let { FuelTrimReport.write(context, w, it, R.string.rep2_fueltrim_section) }

        // ------------------------------------------------------ قائمة الفحص
        data.checklist?.let { run -> checklistBlock(context, w, run, data.checklistItems) }

        // ------------------------------------------------------ الفني والتوقيع
        signatureBlock(context, w, data.techName)

        val dir = File(context.filesDir, "reports").apply { mkdirs() }
        val file = File(dir, "repair_report_" + data.generatedAt + ".pdf")
        w.finish()
        try {
            FileOutputStream(file).use { out ->
                w.pdf.writeTo(out)
            }
        } finally {
            w.pdf.close()
        }
        return file
    }

    // ------------------------------------------------------------ الأقسام

    /** حكم الإصلاح: شريط ملوّن في أعلى التقرير مع الأكواد الباقية. */
    private fun verdictBlock(context: Context, w: PdfWriter, c: RepairComparison) {
        val color = when (c.verdict) {
            RepairVerdict.FIXED -> VERDICT_OK
            RepairVerdict.NOT_FIXED -> VERDICT_BAD
            RepairVerdict.NO_FAULTS_BEFORE -> VERDICT_NEUTRAL
        }
        val title = when (c.verdict) {
            RepairVerdict.FIXED -> context.getString(R.string.rep2_verdict_fixed)
            RepairVerdict.NOT_FIXED -> context.getString(R.string.rep2_verdict_not_fixed)
            RepairVerdict.NO_FAULTS_BEFORE -> context.getString(R.string.rep2_verdict_no_faults)
        }
        w.ensure(46f)
        val top = w.y
        w.fillRoundRect(PAGE_MARGIN, top, PAGE_W - PAGE_MARGIN, top + 34f, 8f, color)
        val p = Paint().apply {
            this.color = Color.WHITE
            textSize = 16f
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = w.bold
        }
        w.paintCentered(p, title, top + 23f)
        w.gap(42f)

        val body = w.bodyPaint()
        if (c.hasRemaining) {
            w.wrap(
                Paint(body).apply { this.color = VERDICT_BAD; typeface = w.bold },
                context.getString(R.string.rep2_remaining_codes, c.remaining.joinToString(" , ")),
            )
        }
        if (c.hasAdded) {
            w.wrap(
                Paint(body).apply { this.color = Color.rgb(150, 100, 10); typeface = w.bold },
                context.getString(R.string.rep2_new_codes, c.added.joinToString(" , ")),
            )
        }
        if (c.cleared.isNotEmpty()) {
            w.wrap(body, context.getString(R.string.rep2_cleared_codes, c.cleared.joinToString(" , ")))
        }
        if (!c.hasRemaining && !c.hasAdded && c.cleared.isEmpty()) {
            w.wrap(body, context.getString(R.string.rep2_no_codes))
        }
        w.gap(2f)
    }

    /**
     * مقارنة القياسات قبل الإصلاح وبعده: تظهر إن وُجدت مقارنة واحدة على الأقل.
     *
     * القيم كما قُرئت (منزلة عشرية واحدة): فلا تُقرَّب إلى عدد صحيح، فيبقى
     * الفرق بين 9.6 و10 ظاهراً كما هو على جانبي عتبة «طبيعي / انتبه».
     */
    private fun beforeAfterBlock(context: Context, w: PdfWriter, data: RepairReportData) {
        val trim = data.trimCompare
        val battery = data.batteryCompare
        if (trim == null && battery == null) return
        w.section(context.getString(R.string.ba_section))
        val body = w.bodyPaint()
        trim?.let { t ->
            val color = when (t.status) {
                CompareStatus.IMPROVED -> VERDICT_OK
                CompareStatus.WORSE -> VERDICT_BAD
                CompareStatus.SAME -> VERDICT_NEUTRAL
            }
            w.wrap(
                Paint(body).apply { this.color = color; typeface = w.bold },
                context.getString(
                    R.string.ba_trim_line,
                    trimValue(t.beforeTotal),
                    trimValue(t.afterTotal),
                ),
            )
            w.wrap(
                w.advicePaint(),
                context.getString(
                    R.string.ba_ctx,
                    context.getString(if (t.bank == 2) R.string.ft_bank2 else R.string.ft_bank1),
                    context.getString(if (t.step == TrimStep.CRUISE) R.string.ft_step_cruise else R.string.ft_step_idle),
                ),
            )
            w.wrap(
                w.advicePaint(),
                context.getString(
                    R.string.ba_status,
                    context.getString(
                        when (t.status) {
                            CompareStatus.IMPROVED -> R.string.ba_status_improved
                            CompareStatus.SAME -> R.string.ba_status_same
                            CompareStatus.WORSE -> R.string.ba_status_worse
                        },
                    ),
                ),
            )
        }
        battery?.rows?.forEach { row ->
            val label = context.getString(
                when (row.metric) {
                    BatteryMetric.CRANKING -> R.string.rep2_battery_cranking
                    BatteryMetric.RUNNING -> R.string.rep2_battery_running
                    BatteryMetric.RUNNING_FAST -> R.string.rep2_battery_running_fast
                },
            )
            w.wrap(
                body,
                context.getString(
                    R.string.ba_battery_line,
                    label,
                    String.format(Locale.US, "%.2f V", row.before),
                    String.format(Locale.US, "%.2f V", row.after),
                ),
            )
            w.wrap(
                w.advicePaint(),
                context.getString(
                    R.string.ba_battery_rating,
                    context.getString(ratingTextRes(row.beforeRating)),
                    context.getString(ratingTextRes(row.afterRating)),
                ),
            )
        }
        w.gap(2f)
    }

    /** قيمة تعديل بنسبة مئوية: إشارة ثم منزلة عشرية واحدة (رمز النسبة من الموارد). */
    private fun trimValue(v: Float): String = String.format(Locale.US, "%+.1f", v)

    /** مورد نص حكم الجهد. */
    private fun ratingTextRes(rating: BatteryRating): Int = when (rating) {
        BatteryRating.GOOD -> R.string.bat_rating_good
        BatteryRating.WEAK -> R.string.bat_rating_weak
        BatteryRating.BAD -> R.string.bat_rating_bad
        BatteryRating.UNKNOWN -> R.string.bat_rating_unknown
    }

    /** جدول الأكواد: قبل وبعد، ثم حالة كل كود. */
    private fun codesBlock(context: Context, w: PdfWriter, c: RepairComparison) {
        w.section(context.getString(R.string.rep2_codes_section))
        val label = Paint().apply {
            color = Color.rgb(21, 84, 120)
            textSize = 12f
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
            typeface = w.bold
        }
        val value = Paint().apply {
            color = Color.BLACK
            textSize = 12f
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
            typeface = w.regular
        }
        val beforeText = c.before.codes.joinToString(" , ") { it.code }
        val afterText = c.after.codes.joinToString(" , ") { it.code }
        val noCodes = context.getString(R.string.rep2_no_codes)
        w.ensure(52f)
        val colWidth = (PAGE_W - 2 * PAGE_MARGIN - 20f) / 2f
        val rightEdge = PAGE_W - PAGE_MARGIN
        val leftEdge = PAGE_MARGIN
        // في العربية: العمود الأيمن «قبل» والعمود الأيسر «بعد»
        val top = w.y
        val y1 = w.columnAt(label, context.getString(R.string.rep2_col_before), rightEdge, colWidth, top)
        val y2 = w.columnAt(label, context.getString(R.string.rep2_col_after), leftEdge + colWidth, colWidth, top)
        var rowTop = maxOf(y1, y2)
        val y3 = w.columnAt(value, beforeText.ifBlank { noCodes }, rightEdge, colWidth, rowTop)
        val y4 = w.columnAt(value, afterText.ifBlank { noCodes }, leftEdge + colWidth, colWidth, rowTop)
        rowTop = maxOf(y3, y4)
        w.y = rowTop
        w.gap(4f)

        // حالة كل كود على حدة
        val body = w.bodyPaint()
        val all = (c.before.codeSet + c.after.codeSet).sorted()
        all.forEach { code ->
            val remaining = c.after.codeSet.contains(code) && c.before.codeSet.contains(code)
            val isNew = c.after.codeSet.contains(code) && !c.before.codeSet.contains(code)
            val state = when {
                remaining -> context.getString(R.string.rep2_state_remaining)
                isNew -> context.getString(R.string.rep2_state_new)
                else -> context.getString(R.string.rep2_state_cleared)
            }
            val color = when {
                remaining -> VERDICT_BAD
                isNew -> Color.rgb(150, 100, 10)
                else -> VERDICT_OK
            }
            w.wrap(
                Paint(body).apply { this.color = color; typeface = w.bold },
                code + " — " + state,
            )
        }
    }

    /** جدول القيم الحية: قبل وبعد جنباً إلى جنب. */
    private fun liveBlock(context: Context, w: PdfWriter, data: RepairReportData) {
        val keys = LinkedHashSet<String>()
        data.before.live.keys.forEach { keys += it }
        data.after.live.keys.forEach { keys += it }
        if (keys.isEmpty()) return
        w.section(context.getString(R.string.rep2_live_section))
        val label = Paint().apply {
            color = Color.rgb(21, 84, 120)
            textSize = 11.5f
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = w.bold
        }
        val value = Paint().apply {
            color = Color.BLACK
            textSize = 11.5f
            isAntiAlias = true
            textAlign = Paint.Align.RIGHT
            typeface = w.regular
        }
        val notRecorded = context.getString(R.string.rep2_not_recorded)
        val colWidth = 130f
        val rightEdge = PAGE_W - PAGE_MARGIN
        val leftEdge = PAGE_MARGIN
        keys.forEach { key ->
            val pid = Pid.entries.firstOrNull { it.name == key }
            val name = if (pid != null) context.getString(pid.labelRes) else key
            val beforeText = formatLive(pid, data.before.live[key], notRecorded)
            val afterText = formatLive(pid, data.after.live[key], notRecorded)
            w.ensure(26f)
            val top = w.y
            // قيمة «قبل» على اليمين، قيمة «بعد» على اليسار، واسم الحساس في الوسط
            val y1 = w.columnAt(value, beforeText, rightEdge, colWidth, top)
            val y2 = w.columnAt(value, afterText, leftEdge + colWidth, colWidth, top)
            val y3 = w.columnAt(label, name, PAGE_W / 2f + 60f, 120f, top)
            w.y = maxOf(y1, maxOf(y2, y3))
        }
    }

    /** تنسيق قيمة حساس: رقم بوحدته، أو «غير مسجّل» إن لم تُسجَّل. */
    private fun formatLive(pid: Pid?, value: Float?, fallback: String): String {
        if (value == null) return fallback
        val digits = pid?.digits ?: 2
        val unit = pid?.unit ?: ""
        return String.format(Locale.US, "%." + digits + "f %s", value, unit).trim()
    }

    /** نتيجة اختبار البطارية والمولد. */
    private fun batteryBlock(context: Context, w: PdfWriter, b: BatteryResult) {
        w.section(context.getString(R.string.rep2_battery_section))
        val body = w.bodyPaint()
        // صف واحد لكل قراءة: التسمية والقيمة وهل يدوية وكيف يُحكم عليها
        data class BatRow(
            val label: String,
            val value: Float?,
            val manual: Boolean,
            val rating: (Float) -> BatteryRating,
        )
        val rows = listOf(
            BatRow(context.getString(R.string.rep2_battery_resting), b.resting, false, BatteryJudge::rateResting),
            BatRow(context.getString(R.string.rep2_battery_cranking), b.cranking, b.crankingManual, BatteryJudge::rateCranking),
            BatRow(context.getString(R.string.rep2_battery_running), b.running, b.runningManual, BatteryJudge::rateRunning),
            BatRow(context.getString(R.string.rep2_battery_running_fast), b.runningFast, b.runningManual, BatteryJudge::rateRunning),
        )
        rows.forEach { row ->
            val value = row.value ?: return@forEach
            val mark = if (row.manual) " (" + context.getString(R.string.rep2_manual_value) + ")" else ""
            w.wrap(
                body,
                row.label + ": " + String.format(Locale.US, "%.2f V", value) + mark +
                    " — " + ratingText(context, row.rating(value)),
            )
        }
        val overall = BatteryJudge.overall(b.resting, b.cranking, b.running)
        w.wrap(
            Paint(body).apply { typeface = w.bold },
            context.getString(R.string.rep2_battery_overall) + ": " + ratingText(context, overall),
        )
        if (b.notes.isNotBlank()) {
            w.wrap(w.advicePaint(), context.getString(R.string.rep_tech_notes) + ": " + b.notes)
        }
    }

    /** نص الحكم على حالة الجهد. */
    private fun ratingText(context: Context, rating: BatteryRating): String = when (rating) {
        BatteryRating.GOOD -> context.getString(R.string.bat_rating_good)
        BatteryRating.WEAK -> context.getString(R.string.bat_rating_weak)
        BatteryRating.BAD -> context.getString(R.string.bat_rating_bad)
        BatteryRating.UNKNOWN -> context.getString(R.string.bat_rating_unknown)
    }

    /** قائمة الفحص: علامة لكل بند وملاحظته، والبنود غير السليمة بالتحذير. */
    private fun checklistBlock(
        context: Context,
        w: PdfWriter,
        run: ChecklistRun,
        items: List<ChecklistItem>,
    ) {
        w.section(context.getString(R.string.rep2_checklist_section))
        val body = w.bodyPaint()
        items.forEach { item ->
            val status = run.statusOf(item.id) ?: return@forEach
            val note = run.noteOf(item.id)
            val mark = status.mark
            val label = when (status) {
                ChecklistStatus.OK -> context.getString(R.string.chk_status_ok)
                ChecklistStatus.NOT_OK -> context.getString(R.string.chk_status_not_ok)
                ChecklistStatus.NA -> context.getString(R.string.chk_status_na)
            }
            val color = if (status == ChecklistStatus.NOT_OK) NOT_OK_COLOR else Color.BLACK
            val text = mark + " " + item.text + " — " + label
            w.wrap(Paint(body).apply { this.color = color }, text)
            if (note.isNotBlank()) {
                w.wrap(w.advicePaint(), "   " + note)
            }
        }
        if (run.notOkCount > 0) {
            w.wrap(
                Paint(body).apply { color = NOT_OK_COLOR; typeface = w.bold },
                context.getString(R.string.rep2_checklist_not_ok, run.notOkCount),
            )
        }
    }

    /** اسم الفني وسطر التوقيع وسطر الملاحظات. */
    private fun signatureBlock(context: Context, w: PdfWriter, techName: String) {
        w.section(context.getString(R.string.rep2_tech_section))
        val body = w.bodyPaint()
        val name = techName.ifBlank { context.getString(R.string.rep2_tech_blank) }
        w.wrap(body, context.getString(R.string.rep2_tech_name) + ": " + name)
        w.gap(20f)
        w.wrap(body, context.getString(R.string.rep2_signature) + ": " + "_".repeat(28))
        w.gap(16f)
        w.wrap(body, context.getString(R.string.rep2_notes_line) + ": " + "_".repeat(28))
    }
}
