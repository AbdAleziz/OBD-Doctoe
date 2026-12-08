package com.obddoctor.report

import android.content.Context
import android.graphics.Paint
import androidx.annotation.StringRes
import com.obddoctor.R
import com.obddoctor.data.FuelTrimRecord
import com.obddoctor.obd.BankTrim
import com.obddoctor.obd.FuelTrimAnalysis
import com.obddoctor.obd.FuelTrimVerdict
import com.obddoctor.obd.LoopState
import com.obddoctor.obd.TrimBlockReason
import com.obddoctor.obd.TrimCauseId
import com.obddoctor.obd.TrimStep
import java.util.Locale

/**
 * تحويل نتيجة تحليل تعديل الوقود إلى نصوص التقرير.
 *
 * مشترك بين تقرير الفحص وتقرير الإصلاح حتى يبقى wording واحداً في الاثنين.
 */
object FuelTrimReport {

    /** نص الحكم. */
    fun verdictText(context: Context, verdict: FuelTrimVerdict): String = when (verdict) {
        FuelTrimVerdict.NORMAL -> context.getString(R.string.ft_verdict_normal)
        FuelTrimVerdict.ATTENTION -> context.getString(R.string.ft_verdict_attention)
        FuelTrimVerdict.PROBLEM -> context.getString(R.string.ft_verdict_problem)
        FuelTrimVerdict.UNCERTAIN -> context.getString(R.string.ft_verdict_uncertain)
        FuelTrimVerdict.BLOCKED -> context.getString(R.string.ft_verdict_blocked)
        FuelTrimVerdict.NOT_APPLICABLE -> context.getString(R.string.ft_verdict_na)
    }

    /** نص سبب عدم الحكم (فارغ إن وُجد حكم). */
    fun blockText(context: Context, reason: TrimBlockReason?): String = when (reason) {
        TrimBlockReason.COOLANT_COLD -> context.getString(R.string.ft_coolant_cold)
        TrimBlockReason.COOLANT_UNKNOWN -> context.getString(R.string.ft_coolant_unknown)
        TrimBlockReason.LOOP_OPEN_COLD -> context.getString(R.string.ft_loop_open_cold)
        TrimBlockReason.LOOP_NOT_CLOSED -> context.getString(R.string.ft_loop_not_closed_msg)
        TrimBlockReason.LOOP_FAULT -> context.getString(R.string.ft_loop_fault)
        TrimBlockReason.ENGINE_OFF -> context.getString(R.string.ft_engine_off)
        TrimBlockReason.INSUFFICIENT_SAMPLES -> context.getString(R.string.ft_insufficient_samples)
        TrimBlockReason.STEP_MISSING -> context.getString(R.string.ft_step_missing)
        TrimBlockReason.DIESEL -> context.getString(R.string.ft_diesel)
        TrimBlockReason.UNSUPPORTED -> context.getString(R.string.ft_unsupported)
        TrimBlockReason.NO_TRIM_DATA -> context.getString(R.string.ft_no_trim_data)
        null -> ""
    }

    /** نص حالة الحلقة المغلقة. */
    fun loopText(context: Context, state: LoopState): String = when (state) {
        LoopState.CLOSED -> context.getString(R.string.ft_loop_closed)
        LoopState.NOT_CLOSED -> context.getString(R.string.ft_loop_not_closed)
        LoopState.UNKNOWN -> context.getString(R.string.ft_loop_unknown)
    }

    /** نص السبب المحتمل. */
    fun causeText(context: Context, id: TrimCauseId, bank: Int): String = when (id) {
        TrimCauseId.VACUUM_LEAK -> context.getString(R.string.ft_cause_vacuum_leak)
        TrimCauseId.WEAK_FUEL -> context.getString(R.string.ft_cause_weak_fuel)
        TrimCauseId.RICH -> context.getString(R.string.ft_cause_rich)
        TrimCauseId.BANK_SPECIFIC -> context.getString(R.string.ft_cause_bank_specific, bank)
        TrimCauseId.UNCLEAR -> context.getString(R.string.ft_cause_unclear)
        TrimCauseId.STORED_DTC -> context.getString(R.string.ft_cause_stored_dtc)
    }

    /** نص «افحص أولاً». */
    fun checkText(context: Context, id: TrimCauseId, bank: Int): String = when (id) {
        TrimCauseId.VACUUM_LEAK -> context.getString(R.string.ft_check_vacuum_leak)
        TrimCauseId.WEAK_FUEL -> context.getString(R.string.ft_check_weak_fuel)
        TrimCauseId.RICH -> context.getString(R.string.ft_check_rich)
        TrimCauseId.BANK_SPECIFIC -> context.getString(R.string.ft_check_bank_specific, bank)
        TrimCauseId.UNCLEAR -> context.getString(R.string.ft_check_unclear)
        TrimCauseId.STORED_DTC -> context.getString(R.string.ft_check_stored_dtc)
    }

    /** اسم البنك. */
    fun bankText(context: Context, bank: Int): String =
        if (bank == 1) context.getString(R.string.ft_bank1) else context.getString(R.string.ft_bank2)

    /** اسم الخطوة. */
    fun stepText(context: Context, step: TrimStep): String = when (step) {
        TrimStep.IDLE -> context.getString(R.string.ft_step_idle)
        TrimStep.CRUISE -> context.getString(R.string.ft_step_cruise)
    }

    /** سطر «تاريخ القياس: ...» حتى لا يُقرأ تحليل قديم في التقرير كأنه قياس اليوم. */
    fun dateLine(context: Context, record: FuelTrimRecord): String =
        context.getString(R.string.ft_report_date) + ": " +
            java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(java.util.Date(record.timestamp))

    /** رقم تعديل منسّق. */
    fun trimText(v: Float?): String =
        if (v == null) "-" else String.format(Locale.US, "%+.1f%%", v)

    /**
     * أرقام كل بنك في كل خطوة: (سطر ، قيمة) جاهزة للطباعة.
     */
    fun numberLines(context: Context, record: FuelTrimRecord): List<Pair<String, String>> {
        val out = ArrayList<Pair<String, String>>()
        record.banks.groupBy { it.bank }.forEach { (bank, rows) ->
            rows.sortedBy { it.step.ordinal }.forEach { row ->
                out += bankText(context, bank) + " — " + stepText(context, row.step) to
                    context.getString(R.string.ft_stft) + ": " + trimText(row.stft) +
                        " | " + context.getString(R.string.ft_ltft) + ": " + trimText(row.ltft) +
                        " | " + context.getString(R.string.ft_total) + ": " + trimText(row.total)
            }
        }
        return out
    }

    /** البنك الذي فيه الخلل (للسبب الخاص بالبنك). */
    fun problemBank(record: FuelTrimRecord): Int =
        record.banks.firstOrNull { it.severity != com.obddoctor.obd.TrimSeverity.NORMAL }?.bank ?: 1

    /**
     * يكتب كتلة «تحليل تعديل الوقود» في تقرير PDF: الحكم والتاريخ وسبب عدم الحكم وحالة
     * الحلقة والأرقام والأسباب المحتملة. مشتركة بين تقرير الفحص وتقرير الإصلاح؛
     * يختلفان في عنوان القسم فقط ([sectionTitle]).
     */
    fun write(context: Context, w: PdfWriter, rec: FuelTrimRecord, @StringRes sectionTitle: Int) {
        w.section(context.getString(sectionTitle))
        val body = w.bodyPaint()
        w.wrap(
            Paint(body).apply { typeface = w.bold },
            context.getString(R.string.ft_report_verdict) + ": " + verdictText(context, rec.verdict),
        )
        // كود خليط فقير مخزّن + تعديل موجب عالٍ: السبب المحتمل في سطر الحكم نفسه
        FuelTrimAnalysis.leanCodeLinks(rec.banks, rec.dtcCodes).forEach { link ->
            w.wrap(
                Paint(body).apply { typeface = w.bold },
                context.getString(R.string.ft_lean_link, link.code, trimText(link.totalPct), bankText(context, link.bank)),
            )
            when (link.pattern) {
                TrimCauseId.VACUUM_LEAK -> w.wrap(w.advicePaint(), "   " + context.getString(R.string.ft_lean_link_vacuum))
                TrimCauseId.WEAK_FUEL -> w.wrap(w.advicePaint(), "   " + context.getString(R.string.ft_lean_link_fuel))
                else -> Unit
            }
        }
        w.wrap(body, dateLine(context, rec))
        val block = blockText(context, rec.blockReason)
        if (block.isNotBlank()) w.wrap(body, block)
        w.wrap(body, context.getString(R.string.ft_loop_title) + ": " + loopText(context, rec.loopState))
        val lines = numberLines(context, rec)
        if (lines.isNotEmpty()) w.wrap(body, context.getString(R.string.ft_report_numbers))
        lines.forEach { (label, value) ->
            w.wrap(body, label + ": " + value)
        }
        if (rec.causes.isNotEmpty()) {
            w.wrap(body, context.getString(R.string.ft_report_causes))
            val bank = problemBank(rec)
            rec.causes.forEach { c ->
                w.wrap(body, "- " + causeText(context, c, bank))
                w.wrap(w.advicePaint(), "   " + checkText(context, c, bank))
            }
        }
    }
}
