package com.obddoctor.report

import com.obddoctor.data.BatteryResult
import com.obddoctor.data.FaultSnapshot
import com.obddoctor.data.FuelTrimRecord
import com.obddoctor.data.MeasurePhase
import com.obddoctor.data.VehicleStore
import com.obddoctor.obd.BankTrim
import com.obddoctor.obd.BatteryJudge
import com.obddoctor.obd.BatteryRating
import com.obddoctor.obd.FuelTrimVerdict
import com.obddoctor.obd.TrimStep
import kotlin.math.abs

/**
 * كل عتبات مقارنة «قبل / بعد» في مكان واحد.
 *
 * الغرض: أن تبقى القيم قابلة للمراجعة من ملف واحد، فلا تتفرّق في الشيفرة.
 */
object BeforeAfterConfig {

    /**
     * فرق التعديل المقبول بين القياسين قبل الحكم بأن القياس «تحسّن» أو «أسوأ»
     * (نسبة مئوية): فارق أصغر من هذا يُعدّ «دون تغيير».
     */
    const val SAME_TOLERANCE_PCT = 1.0f
}

/** حالة المقارنة بين قياسين. */
enum class CompareStatus {
    /** التعديل اقترب من الصفر. */
    IMPROVED,

    /** التعديل لم يتغيّر يُذكر. */
    SAME,

    /** التعديل ابتعد عن الصفر. */
    WORSE,
}

/** مقارنة تعديل وقود بين قياسين (قبل الإصلاح وبعده). */
data class TrimCompare(
    /** مجموع التعديل (٪) في القياس قبل الإصلاح. */
    val beforeTotal: Float,
    /** مجموع التعديل (٪) في القياس بعد الإصلاح. */
    val afterTotal: Float,
    /** البنك الذي قيس فيه (1 أو 2). */
    val bank: Int,
    /** الخطوة التي قيس فيها (اللاحم أو السرعة الثابتة). */
    val step: TrimStep,
    /** نتيجة المقارنة. */
    val status: CompareStatus,
)

/** قياس بطارية واحد قابل للمقارنة. */
enum class BatteryMetric {
    /** أثناء التقليب. */
    CRANKING,

    /** المحرك دائر. */
    RUNNING,

    /** المحرك دائر عند سرعة أعلى. */
    RUNNING_FAST,
}

/** سطر واحد في مقارنة البطارية. */
data class BatteryRowCompare(
    val metric: BatteryMetric,
    /** الجهد قبل الإصلاح (فولت). */
    val before: Float,
    /** الجهد بعد الإصلاح (فولت). */
    val after: Float,
    /** حكم الجهد قبل الإصلاح. */
    val beforeRating: BatteryRating,
    /** حكم الجهد بعد الإصلاح. */
    val afterRating: BatteryRating,
)

/** مقارنة بطارية كاملة (مجموعة سطور). */
data class BatteryCompare(val rows: List<BatteryRowCompare>)

/**
 * مقارنة قياسات ما قبل الإصلاح بما بعده.
 *
 * المبدأ: كل منطق هنا دوال خالصة بلا أندرويد ولا Compose، فتُختبر وحدها،
 * والواجهة تعرض نتيجتها فقط.
 *
 * قاعدة الأم: ما لا قيمة بلا تحقق. فإذا لم يوجد قياسان موسومان لنفس السيارة
 * ولنفس الفترة، فلا مقارنة تُعرض ولا تُخمَّن.
 */
object BeforeAfter {

    /**
     * يختار زوج القياسات (قبل / بعد) من سجلات موسومة بمرحلة.
     *
     * القواعد:
     *  - رقم الهيكل يجب أن يكون موجوداً ومطابقاً (بعد التطبيع) بين اللقطتين
     *    وبين السجلات، وإلا فلا مقارنة.
     *  - «قبل»: أحدث سجل موسوم [MeasurePhase.BEFORE] بتاريخ <= تاريخ لقطة «بعد».
     *  - «بعد»: أحدث سجل موسوم [MeasurePhase.AFTER] بتاريخ > تاريخ سجل «قبل».
     *  - السجلات بلا تصنيف ([MeasurePhase.UNSET]) لا تدخل في المقارنة إطلاقاً.
     */
    private fun <T> selectPair(
        records: List<T>,
        beforeSnap: FaultSnapshot,
        afterSnap: FaultSnapshot,
        phaseOf: (T) -> MeasurePhase,
        timeOf: (T) -> Long,
        vinOf: (T) -> String,
    ): Pair<T, T>? {
        val vin = commonVin(beforeSnap, afterSnap) ?: return null
        val mine = records.filter {
            vinOf(it).isNotBlank() && VehicleStore.normalize(vinOf(it)) == vin
        }
        val before = mine
            .filter { phaseOf(it) == MeasurePhase.BEFORE && timeOf(it) <= afterSnap.timestamp }
            .maxByOrNull { timeOf(it) }
            ?: return null
        val after = mine
            .filter { phaseOf(it) == MeasurePhase.AFTER && timeOf(it) > timeOf(before) }
            .maxByOrNull { timeOf(it) }
            ?: return null
        return before to after
    }

    /** رقم الهيكل المشترك بين اللقطتين، أو null إن كان فارغاً أو مختلفاً. */
    private fun commonVin(beforeSnap: FaultSnapshot, afterSnap: FaultSnapshot): String? {
        val a = beforeSnap.vin.trim()
        val b = afterSnap.vin.trim()
        if (a.isEmpty() || b.isEmpty()) return null
        val normalized = VehicleStore.normalize(a)
        if (normalized != VehicleStore.normalize(b)) return null
        return normalized
    }

    /** زوج قياسات تعديل الوقود (قبل / بعد) من سجلات السيارة. */
    fun selectTrimPair(
        records: List<FuelTrimRecord>,
        beforeSnap: FaultSnapshot,
        afterSnap: FaultSnapshot,
    ): Pair<FuelTrimRecord, FuelTrimRecord>? = selectPair(
        records,
        beforeSnap,
        afterSnap,
        { it.phase },
        { it.timestamp },
        { it.vin },
    )

    /** زوج قياسات البطارية (قبل / بعد) من سجلات السيارة. */
    fun selectBatteryPair(
        records: List<BatteryResult>,
        beforeSnap: FaultSnapshot,
        afterSnap: FaultSnapshot,
    ): Pair<BatteryResult, BatteryResult>? = selectPair(
        records,
        beforeSnap,
        afterSnap,
        { it.phase },
        { it.timestamp },
        { it.vin },
    )

    /**
     * مقارنة تعديل الوقود بين قياسين موسومين.
     *
     * الخلية المقارنة: أكبر تعديل مطلق في قياس «قبل» (وعند التعادل: البنك
     * الأول ثم خطوة اللاحم)، وتؤخذ قيمة «بعد» من الخلية نفسها في قياس «بعد».
     *
     * لا مقارنة إن كان حكم أي من القياسين لا يحتمل مقارنة (موقوف، لا يمكن
     * الجزم، لا ينطبق): فلا نقيس الفرق بين قياس لا معنى له.
     */
    fun compareTrim(before: FuelTrimRecord, after: FuelTrimRecord): TrimCompare? {
        if (!comparable(before.verdict) || !comparable(after.verdict)) return null
        val (cell, beforeTotal) = pickCell(before.banks) ?: return null
        val afterCell = after.banks.firstOrNull { it.bank == cell.bank && it.step == cell.step }
        val afterTotal = afterCell?.total ?: return null
        val status = when {
            abs(afterTotal) <= abs(beforeTotal) - BeforeAfterConfig.SAME_TOLERANCE_PCT ->
                CompareStatus.IMPROVED
            abs(afterTotal) >= abs(beforeTotal) + BeforeAfterConfig.SAME_TOLERANCE_PCT ->
                CompareStatus.WORSE
            else -> CompareStatus.SAME
        }
        return TrimCompare(beforeTotal, afterTotal, cell.bank, cell.step, status)
    }

    /**
     * مقارنة البطارية بين قياسين موسومين.
     *
     * - كل قياس يدخل السطر فقط إن كانت له قيمة في الطرفين متطابقة المصدر
     *   (يدوي بأفوميتر أو آلي بجهاز): فلا نقارن قيمة أفوميتر بقيمة جهاز.
     * - الجهد الساكن لا يُقارن: يعتمد على حالة الشحن لحظة القياس.
     * - حكم كل طرف من [BatteryJudge] (لا حدود جديدة).
     */
    fun compareBattery(before: BatteryResult, after: BatteryResult): BatteryCompare? {
        val rows = ArrayList<BatteryRowCompare>(3)
        addRow(
            rows, BatteryMetric.CRANKING,
            before.cranking, after.cranking,
            before.crankingManual, after.crankingManual,
            BatteryJudge::rateCranking,
        )
        addRow(
            rows, BatteryMetric.RUNNING,
            before.running, after.running,
            before.runningManual, after.runningManual,
            BatteryJudge::rateRunning,
        )
        addRow(
            rows, BatteryMetric.RUNNING_FAST,
            before.runningFast, after.runningFast,
            before.runningManual, after.runningManual,
            BatteryJudge::rateRunning,
        )
        return if (rows.isEmpty()) null else BatteryCompare(rows)
    }

    /** مقارنة تعديل الوقود جاهزة للعرض (اختيار الزوج ثم المقارنة). */
    fun trimCompareFor(
        records: List<FuelTrimRecord>,
        beforeSnap: FaultSnapshot,
        afterSnap: FaultSnapshot,
    ): TrimCompare? {
        val (before, after) = selectTrimPair(records, beforeSnap, afterSnap) ?: return null
        return compareTrim(before, after)
    }

    /** مقارنة البطارية جاهزة للعرض (اختيار الزوج ثم المقارنة). */
    fun batteryCompareFor(
        records: List<BatteryResult>,
        beforeSnap: FaultSnapshot,
        afterSnap: FaultSnapshot,
    ): BatteryCompare? {
        val (before, after) = selectBatteryPair(records, beforeSnap, afterSnap) ?: return null
        return compareBattery(before, after)
    }

    /** يسطر قياس واحد إن كانت قيمته في الطرفين موجودتين ومصدرهما واحد. */
    private fun addRow(
        rows: MutableList<BatteryRowCompare>,
        metric: BatteryMetric,
        before: Float?,
        after: Float?,
        beforeManual: Boolean,
        afterManual: Boolean,
        rate: (Float) -> BatteryRating,
    ) {
        if (before == null || after == null) return
        if (beforeManual != afterManual) return
        rows += BatteryRowCompare(metric, before, after, rate(before), rate(after))
    }

    /** الخلية (بنك + خطوة) ذات أكبر تعديل مطلق، مع قيمتها. */
    private fun pickCell(banks: List<BankTrim>): Pair<BankTrim, Float>? {
        val best = banks
            .filter { it.total != null }
            .sortedWith(
                compareByDescending<BankTrim> { abs(it.total ?: 0f) }
                    .thenBy { it.bank }
                    .thenBy { it.step.ordinal },
            )
            .firstOrNull()
            ?: return null
        val total = best.total ?: return null
        return best to total
    }

    /** الأحكام التي تحتمل المقارنة: الطبيعي والانتباه والمشكلة فقط. */
    private fun comparable(v: FuelTrimVerdict): Boolean = when (v) {
        FuelTrimVerdict.NORMAL, FuelTrimVerdict.ATTENTION, FuelTrimVerdict.PROBLEM -> true
        else -> false
    }
}
